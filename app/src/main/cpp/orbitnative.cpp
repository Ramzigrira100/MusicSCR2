// Orbit Mod Menu — native hook layer (arm64-v8a)
//
// Loaded by the LSPosed module inside the target game/app process.
// Provides:
//   * ShadowHook inline hooks on exported symbols or IL2CPP MethodInfo entries
//   * Const / Log / Arg hook modes for primitives and references
//   * IL2CPP class inspector (class/method lookup through exported il2cpp_* API)
//   * In-memory log queue polled by the Java module and forwarded to the menu
//
// Only the arm64 AAPCS64 register layout is supported. Hooks with more than
// 8 integer-class or 8 floating-point arguments cannot be forwarded (Const
// mode still works because it never calls the original).
//
// This file contains no STL usage and no callbacks into Java from hook threads;
// everything is C-style so it links without libc++_shared.

#include <jni.h>
#include <android/log.h>
#include <dlfcn.h>
#include <errno.h>
#include <pthread.h>
#include <stdarg.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#include "shadowhook.h"

#define LOG_TAG "OrbitNative"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

#define MAX_HOOKS 16
#define MAX_LOGS 64
#define LOG_LINE 300
#define MAX_CALL_LOGS 20
#define RESULT_SIZE 1200
#define INSPECT_SIZE 7000

enum {
    MODE_CONST = 0,
    MODE_LOG = 1,
    MODE_ARG = 2
};

enum {
    RET_INT = 0,
    RET_FLOAT = 1,
    RET_DOUBLE = 2,
    RET_VOID = 3
};

enum {
    ARG_TYPE_INT = 0,
    ARG_TYPE_FLOAT = 1,
    ARG_TYPE_DOUBLE = 2
};

struct HookSlot {
    int used;
    int mode;
    int retType;
    int argIsFp;
    int argReg;
    uint64_t constBits;
    float constFloat;
    double constDouble;
    uint64_t argBits;
    char name[180];
    char argDesc[64];
    int callCount;
    void* target;
    void* stub;
    void* orig;
};

static HookSlot g_slots[MAX_HOOKS];
static pthread_mutex_t g_install_mutex = PTHREAD_MUTEX_INITIALIZER;
static pthread_mutex_t g_log_mutex = PTHREAD_MUTEX_INITIALIZER;
static char g_logs[MAX_LOGS][LOG_LINE];
static int g_log_head = 0;
static int g_log_tail = 0;
static int g_log_count = 0;

static int g_sh_state = 0; // 0 = not initialized, 1 = ready, -1 = failed
static int g_sh_init_r = 0;
static int g_sh_init_errno = 0;

static inline double bitsToDouble(uint64_t bits) {
    union {
        uint64_t u;
        double d;
    } x;
    x.u = bits;
    return x.d;
}

static inline uint64_t doubleToBits(double d) {
    union {
        uint64_t u;
        double d;
    } x;
    x.d = d;
    return x.u;
}

static inline uint32_t floatToBits(float f) {
    union {
        uint32_t u;
        float f;
    } x;
    x.f = f;
    return x.u;
}

static void copyJString(JNIEnv* env, jstring s, char* out, size_t outSize) {
    if (outSize == 0) return;
    out[0] = '\0';
    if (s == NULL) return;
    const char* p = env->GetStringUTFChars(s, NULL);
    if (p == NULL) return;
    strncpy(out, p, outSize - 1);
    out[outSize - 1] = '\0';
    env->ReleaseStringUTFChars(s, p);
}

static char* trimInPlace(char* s) {
    if (s == NULL) return s;
    while (*s == ' ' || *s == '\t' || *s == '\r' || *s == '\n') s++;
    size_t n = strlen(s);
    while (n > 0 && (s[n - 1] == ' ' || s[n - 1] == '\t'
                     || s[n - 1] == '\r' || s[n - 1] == '\n')) {
        s[--n] = '\0';
    }
    return s;
}

static int parseI64(const char* raw, uint64_t* out) {
    if (raw == NULL) return 0;
    char buf[128];
    strncpy(buf, raw, sizeof(buf) - 1);
    buf[sizeof(buf) - 1] = '\0';
    char* s = trimInPlace(buf);
    if (*s == '\0') return 0;
    if (strcmp(s, "true") == 0) {
        *out = 1;
        return 1;
    }
    if (strcmp(s, "false") == 0) {
        *out = 0;
        return 1;
    }
    char* end = NULL;
    errno = 0;
    if (s[0] == '-') {
        long long v = strtoll(s, &end, 0);
        if (end == s) return 0;
        *out = (uint64_t)v;
        return 1;
    }
    unsigned long long v = strtoull(s, &end, 0);
    if (end == s) return 0;
    *out = (uint64_t)v;
    return 1;
}

static int parseDoubleValue(const char* raw, double* out) {
    if (raw == NULL) return 0;
    char buf[128];
    strncpy(buf, raw, sizeof(buf) - 1);
    buf[sizeof(buf) - 1] = '\0';
    char* s = trimInPlace(buf);
    if (*s == '\0') return 0;
    char* end = NULL;
    errno = 0;
    double v = strtod(s, &end);
    if (end == s) return 0;
    *out = v;
    return 1;
}

static int parseMode(const char* s, int* mode) {
    if (s == NULL) return 0;
    if (strcmp(s, "const") == 0) {
        *mode = MODE_CONST;
        return 1;
    }
    if (strcmp(s, "log") == 0) {
        *mode = MODE_LOG;
        return 1;
    }
    if (strcmp(s, "arg") == 0) {
        *mode = MODE_ARG;
        return 1;
    }
    return 0;
}

static int parseRetType(const char* s, int* ret) {
    if (s == NULL || *s == '\0') {
        *ret = RET_INT;
        return 1;
    }
    if (strcmp(s, "int") == 0 || strcmp(s, "int64") == 0
            || strcmp(s, "long") == 0 || strcmp(s, "bool") == 0
            || strcmp(s, "pointer") == 0) {
        *ret = RET_INT;
        return 1;
    }
    if (strcmp(s, "float") == 0) {
        *ret = RET_FLOAT;
        return 1;
    }
    if (strcmp(s, "double") == 0) {
        *ret = RET_DOUBLE;
        return 1;
    }
    if (strcmp(s, "void") == 0) {
        *ret = RET_VOID;
        return 1;
    }
    return 0;
}

static int parseArgType(const char* s, int* argType) {
    if (s == NULL || *s == '\0' || strcmp(s, "int") == 0) {
        *argType = ARG_TYPE_INT;
        return 1;
    }
    if (strcmp(s, "float") == 0) {
        *argType = ARG_TYPE_FLOAT;
        return 1;
    }
    if (strcmp(s, "double") == 0) {
        *argType = ARG_TYPE_DOUBLE;
        return 1;
    }
    return 0;
}

static void pushLog(const char* fmt, ...) {
    char line[LOG_LINE];
    va_list ap;
    va_start(ap, fmt);
    vsnprintf(line, sizeof(line), fmt, ap);
    va_end(ap);
    line[LOG_LINE - 1] = '\0';
    pthread_mutex_lock(&g_log_mutex);
    if (g_log_count >= MAX_LOGS) {
        g_log_tail = (g_log_tail + 1) % MAX_LOGS;
        g_log_count--;
    }
    strncpy(g_logs[g_log_head], line, LOG_LINE - 1);
    g_logs[g_log_head][LOG_LINE - 1] = '\0';
    g_log_head = (g_log_head + 1) % MAX_LOGS;
    g_log_count++;
    pthread_mutex_unlock(&g_log_mutex);
}

static void formatArgs(char* out, size_t outSize, const int64_t* A, const double* D) {
    snprintf(out, outSize,
             "x0=%lld x1=%lld x2=%lld x3=%lld f0=%.3f f1=%.3f",
             (long long)A[0], (long long)A[1], (long long)A[2], (long long)A[3],
             D[0], D[1]);
}

static void appendLogInt(HookSlot* s, const int64_t* A, const double* D, int64_t r) {
    int n = __atomic_add_fetch(&s->callCount, 1, __ATOMIC_RELAXED);
    if (n > MAX_CALL_LOGS) return;
    if (s->mode == MODE_LOG) {
        char args[180];
        formatArgs(args, sizeof(args), A, D);
        pushLog("%s #%d %s -> %lld (0x%llx)", s->name, n, args,
                (long long)r, (unsigned long long)r);
    } else {
        pushLog("%s #%d %s -> %lld", s->name, n, s->argDesc, (long long)r);
    }
}

static void appendLogFloat(HookSlot* s, const int64_t* A, const double* D, float r) {
    int n = __atomic_add_fetch(&s->callCount, 1, __ATOMIC_RELAXED);
    if (n > MAX_CALL_LOGS) return;
    if (s->mode == MODE_LOG) {
        char args[180];
        formatArgs(args, sizeof(args), A, D);
        pushLog("%s #%d %s -> %.4f", s->name, n, args, (double)r);
    } else {
        pushLog("%s #%d %s -> %.4f", s->name, n, s->argDesc, (double)r);
    }
}

static void appendLogDouble(HookSlot* s, const int64_t* A, const double* D, double r) {
    int n = __atomic_add_fetch(&s->callCount, 1, __ATOMIC_RELAXED);
    if (n > MAX_CALL_LOGS) return;
    if (s->mode == MODE_LOG) {
        char args[180];
        formatArgs(args, sizeof(args), A, D);
        pushLog("%s #%d %s -> %.4f", s->name, n, args, r);
    } else {
        pushLog("%s #%d %s -> %.4f", s->name, n, s->argDesc, r);
    }
}

static void appendLogVoid(HookSlot* s, const int64_t* A, const double* D) {
    int n = __atomic_add_fetch(&s->callCount, 1, __ATOMIC_RELAXED);
    if (n > MAX_CALL_LOGS) return;
    if (s->mode == MODE_LOG) {
        char args[180];
        formatArgs(args, sizeof(args), A, D);
        pushLog("%s #%d %s -> void", s->name, n, args);
    } else {
        pushLog("%s #%d %s -> void", s->name, n, s->argDesc);
    }
}

static void applyArg(HookSlot* s, int64_t* A, double* D) {
    if (s->mode != MODE_ARG) return;
    if (s->argIsFp) {
        double raw = bitsToDouble(s->argBits);
        switch (s->argReg) {
            case 0: D[0] = raw; break;
            case 1: D[1] = raw; break;
            case 2: D[2] = raw; break;
            case 3: D[3] = raw; break;
            case 4: D[4] = raw; break;
            case 5: D[5] = raw; break;
            case 6: D[6] = raw; break;
            case 7: D[7] = raw; break;
            default: break;
        }
    } else {
        int64_t v = (int64_t)s->argBits;
        switch (s->argReg) {
            case 0: A[0] = v; break;
            case 1: A[1] = v; break;
            case 2: A[2] = v; break;
            case 3: A[3] = v; break;
            case 4: A[4] = v; break;
            case 5: A[5] = v; break;
            case 6: A[6] = v; break;
            case 7: A[7] = v; break;
            default: break;
        }
    }
}

typedef int64_t (*OrigIntFn)(int64_t, int64_t, int64_t, int64_t, int64_t, int64_t,
                             int64_t, int64_t, double, double, double, double,
                             double, double, double, double);
typedef float (*OrigFloatFn)(int64_t, int64_t, int64_t, int64_t, int64_t, int64_t,
                             int64_t, int64_t, double, double, double, double,
                             double, double, double, double);
typedef double (*OrigDoubleFn)(int64_t, int64_t, int64_t, int64_t, int64_t, int64_t,
                               int64_t, int64_t, double, double, double, double,
                               double, double, double, double);
typedef void (*OrigVoidFn)(int64_t, int64_t, int64_t, int64_t, int64_t, int64_t,
                           int64_t, int64_t, double, double, double, double,
                           double, double, double, double);

template <int S>
struct Hooks {
    static int64_t proxyInt(int64_t a0, int64_t a1, int64_t a2, int64_t a3,
                            int64_t a4, int64_t a5, int64_t a6, int64_t a7,
                            double d0, double d1, double d2, double d3,
                            double d4, double d5, double d6, double d7) {
        HookSlot* s = &g_slots[S];
        if (!s->used) {
            SHADOWHOOK_POP_STACK();
            return 0;
        }
        if (s->mode == MODE_CONST) {
            SHADOWHOOK_POP_STACK();
            return (int64_t)s->constBits;
        }
        int64_t A[8] = {a0, a1, a2, a3, a4, a5, a6, a7};
        double D[8] = {d0, d1, d2, d3, d4, d5, d6, d7};
        applyArg(s, A, D);
        OrigIntFn orig = (OrigIntFn)shadowhook_get_prev_func(
                (void*)&Hooks<S>::proxyInt);
        int64_t r = orig ? orig(A[0], A[1], A[2], A[3], A[4], A[5], A[6], A[7],
                                D[0], D[1], D[2], D[3], D[4], D[5], D[6], D[7])
                         : 0;
        appendLogInt(s, A, D, r);
        SHADOWHOOK_POP_STACK();
        return r;
    }

    static float proxyFloat(int64_t a0, int64_t a1, int64_t a2, int64_t a3,
                            int64_t a4, int64_t a5, int64_t a6, int64_t a7,
                            double d0, double d1, double d2, double d3,
                            double d4, double d5, double d6, double d7) {
        HookSlot* s = &g_slots[S];
        if (!s->used) {
            SHADOWHOOK_POP_STACK();
            return 0.0f;
        }
        if (s->mode == MODE_CONST) {
            SHADOWHOOK_POP_STACK();
            return s->constFloat;
        }
        int64_t A[8] = {a0, a1, a2, a3, a4, a5, a6, a7};
        double D[8] = {d0, d1, d2, d3, d4, d5, d6, d7};
        applyArg(s, A, D);
        OrigFloatFn orig = (OrigFloatFn)shadowhook_get_prev_func(
                (void*)&Hooks<S>::proxyFloat);
        float r = orig ? orig(A[0], A[1], A[2], A[3], A[4], A[5], A[6], A[7],
                              D[0], D[1], D[2], D[3], D[4], D[5], D[6], D[7])
                       : 0.0f;
        appendLogFloat(s, A, D, r);
        SHADOWHOOK_POP_STACK();
        return r;
    }

    static double proxyDouble(int64_t a0, int64_t a1, int64_t a2, int64_t a3,
                              int64_t a4, int64_t a5, int64_t a6, int64_t a7,
                              double d0, double d1, double d2, double d3,
                              double d4, double d5, double d6, double d7) {
        HookSlot* s = &g_slots[S];
        if (!s->used) {
            SHADOWHOOK_POP_STACK();
            return 0.0;
        }
        if (s->mode == MODE_CONST) {
            SHADOWHOOK_POP_STACK();
            return s->constDouble;
        }
        int64_t A[8] = {a0, a1, a2, a3, a4, a5, a6, a7};
        double D[8] = {d0, d1, d2, d3, d4, d5, d6, d7};
        applyArg(s, A, D);
        OrigDoubleFn orig = (OrigDoubleFn)shadowhook_get_prev_func(
                (void*)&Hooks<S>::proxyDouble);
        double r = orig ? orig(A[0], A[1], A[2], A[3], A[4], A[5], A[6], A[7],
                               D[0], D[1], D[2], D[3], D[4], D[5], D[6], D[7])
                        : 0.0;
        appendLogDouble(s, A, D, r);
        SHADOWHOOK_POP_STACK();
        return r;
    }

    static void proxyVoid(int64_t a0, int64_t a1, int64_t a2, int64_t a3,
                          int64_t a4, int64_t a5, int64_t a6, int64_t a7,
                          double d0, double d1, double d2, double d3,
                          double d4, double d5, double d6, double d7) {
        HookSlot* s = &g_slots[S];
        if (!s->used) {
            SHADOWHOOK_POP_STACK();
            return;
        }
        if (s->mode == MODE_CONST) {
            SHADOWHOOK_POP_STACK();
            return;
        }
        int64_t A[8] = {a0, a1, a2, a3, a4, a5, a6, a7};
        double D[8] = {d0, d1, d2, d3, d4, d5, d6, d7};
        applyArg(s, A, D);
        OrigVoidFn orig = (OrigVoidFn)shadowhook_get_prev_func(
                (void*)&Hooks<S>::proxyVoid);
        if (orig) {
            orig(A[0], A[1], A[2], A[3], A[4], A[5], A[6], A[7],
                 D[0], D[1], D[2], D[3], D[4], D[5], D[6], D[7]);
        }
        appendLogVoid(s, A, D);
        SHADOWHOOK_POP_STACK();
    }
};

static void* proxyFor(int slot, int retType) {
    switch (slot) {
#define PROXY_CASE(N)                                                         \
    case N:                                                                   \
        switch (retType) {                                                    \
            case RET_INT: return (void*)&Hooks<N>::proxyInt;                  \
            case RET_FLOAT: return (void*)&Hooks<N>::proxyFloat;              \
            case RET_DOUBLE: return (void*)&Hooks<N>::proxyDouble;            \
            default: return (void*)&Hooks<N>::proxyVoid;                      \
        }
        PROXY_CASE(0)
        PROXY_CASE(1)
        PROXY_CASE(2)
        PROXY_CASE(3)
        PROXY_CASE(4)
        PROXY_CASE(5)
        PROXY_CASE(6)
        PROXY_CASE(7)
        PROXY_CASE(8)
        PROXY_CASE(9)
        PROXY_CASE(10)
        PROXY_CASE(11)
        PROXY_CASE(12)
        PROXY_CASE(13)
        PROXY_CASE(14)
        PROXY_CASE(15)
#undef PROXY_CASE
        default:
            return NULL;
    }
}

static int ensureShadowhook(char* err, size_t errSize) {
    pthread_mutex_lock(&g_install_mutex);
    if (g_sh_state == 1) {
        pthread_mutex_unlock(&g_install_mutex);
        return 1;
    }
    if (g_sh_state == 0) {
        g_sh_init_r = shadowhook_init(SHADOWHOOK_MODE_SHARED, false);
        g_sh_init_errno = g_sh_init_r;
        if (g_sh_init_r == 0) {
            g_sh_state = 1;
        } else {
            g_sh_state = -1;
        }
    }
    int ok = g_sh_state == 1;
    int r = g_sh_init_r;
    int e = g_sh_init_errno;
    pthread_mutex_unlock(&g_install_mutex);
    if (!ok && err != NULL && errSize > 0) {
        const char* msg = shadowhook_to_errmsg(e);
        snprintf(err, errSize, "فشل تهيئة ShadowHook (r=%d, errno=%d: %s)",
                 r, e, msg ? msg : "unknown");
    }
    return ok;
}

static int installAt(void* target, const char* name, int mode, int retType,
                     const char* value, int argIsFp, int argReg, int argType,
                     char* out, size_t outSize) {
    if (target == NULL) {
        snprintf(out, outSize, "ERR|العنوان الأصلي فارغ");
        return 0;
    }
    char shErr[180];
    if (!ensureShadowhook(shErr, sizeof(shErr))) {
        snprintf(out, outSize, "ERR|%s", shErr);
        return 0;
    }

    HookSlot* slot = NULL;
    pthread_mutex_lock(&g_install_mutex);
    for (int i = 0; i < MAX_HOOKS; i++) {
        if (g_slots[i].used && g_slots[i].target == target) {
            pthread_mutex_unlock(&g_install_mutex);
            snprintf(out, outSize,
                     "ERR|هذا العنوان مربوط بالفعل (%s)", g_slots[i].name);
            return 0;
        }
    }
    for (int i = 0; i < MAX_HOOKS; i++) {
        if (!g_slots[i].used) {
            slot = &g_slots[i];
            break;
        }
    }
    if (slot == NULL) {
        pthread_mutex_unlock(&g_install_mutex);
        snprintf(out, outSize, "ERR|امتلأت خانة الهوكات الأصلية (%d)", MAX_HOOKS);
        return 0;
    }

    uint64_t constBits = 0;
    float constFloat = 0.0f;
    double constDouble = 0.0;
    uint64_t argBits = 0;
    char argDesc[64];
    argDesc[0] = '\0';

    if (mode == MODE_CONST) {
        if (retType == RET_INT) {
            if (!parseI64(value, &constBits)) {
                pthread_mutex_unlock(&g_install_mutex);
                snprintf(out, outSize, "ERR|قيمة رقمية غير صالحة: %s",
                         value ? value : "");
                return 0;
            }
        } else if (retType == RET_FLOAT) {
            double d = 0.0;
            if (!parseDoubleValue(value, &d)) {
                pthread_mutex_unlock(&g_install_mutex);
                snprintf(out, outSize, "ERR|قيمة float غير صالحة: %s",
                         value ? value : "");
                return 0;
            }
            constFloat = (float)d;
            constBits = floatToBits(constFloat);
        } else if (retType == RET_DOUBLE) {
            if (!parseDoubleValue(value, &constDouble)) {
                pthread_mutex_unlock(&g_install_mutex);
                snprintf(out, outSize, "ERR|قيمة double غير صالحة: %s",
                         value ? value : "");
                return 0;
            }
            constBits = doubleToBits(constDouble);
        }
    } else if (mode == MODE_ARG) {
        if (argReg < 0 || argReg > 7) {
            pthread_mutex_unlock(&g_install_mutex);
            snprintf(out, outSize,
                     "ERR|رقم سجل المعامل يجب أن يكون بين 0 و 7 (المطلوب %d)",
                     argReg);
            return 0;
        }
        if (argType == ARG_TYPE_FLOAT) {
            double d = 0.0;
            if (!parseDoubleValue(value, &d)) {
                pthread_mutex_unlock(&g_install_mutex);
                snprintf(out, outSize, "ERR|قيمة float غير صالحة: %s",
                         value ? value : "");
                return 0;
            }
            float f = (float)d;
            argBits = (uint64_t)floatToBits(f);
            snprintf(argDesc, sizeof(argDesc), "d%d=%.4f", argReg, (double)f);
        } else if (argType == ARG_TYPE_DOUBLE) {
            double d = 0.0;
            if (!parseDoubleValue(value, &d)) {
                pthread_mutex_unlock(&g_install_mutex);
                snprintf(out, outSize, "ERR|قيمة double غير صالحة: %s",
                         value ? value : "");
                return 0;
            }
            argBits = doubleToBits(d);
            snprintf(argDesc, sizeof(argDesc), "d%d=%.4f", argReg, d);
        } else {
            if (!parseI64(value, &argBits)) {
                pthread_mutex_unlock(&g_install_mutex);
                snprintf(out, outSize, "ERR|قيمة رقمية غير صالحة: %s",
                         value ? value : "");
                return 0;
            }
            snprintf(argDesc, sizeof(argDesc), "x%d=%lld", argReg,
                     (long long)(int64_t)argBits);
        }
    }

    memset(slot, 0, sizeof(*slot));
    slot->mode = mode;
    slot->retType = retType;
    slot->argIsFp = argIsFp ? 1 : 0;
    slot->argReg = argReg;
    slot->constBits = constBits;
    slot->constFloat = constFloat;
    slot->constDouble = constDouble;
    slot->argBits = argBits;
    strncpy(slot->name, name ? name : "hook", sizeof(slot->name) - 1);
    slot->name[sizeof(slot->name) - 1] = '\0';
    strncpy(slot->argDesc, argDesc, sizeof(slot->argDesc) - 1);
    slot->argDesc[sizeof(slot->argDesc) - 1] = '\0';
    slot->target = target;

    int idx = (int)(slot - g_slots);
    void* proxy = proxyFor(idx, retType);
    if (proxy == NULL) {
        memset(slot, 0, sizeof(*slot));
        pthread_mutex_unlock(&g_install_mutex);
        snprintf(out, outSize, "ERR|تعذر تجهيز proxy للخانة %d", idx);
        return 0;
    }
    slot->used = 1;
    void* orig = NULL;
    void* stub = shadowhook_hook_sym_addr(target, proxy, &orig);
    if (stub == NULL) {
        int e = shadowhook_get_errno();
        const char* msg = shadowhook_to_errmsg(e);
        memset(slot, 0, sizeof(*slot));
        pthread_mutex_unlock(&g_install_mutex);
        snprintf(out, outSize, "ERR|فشل تثبيت Hook (errno=%d: %s)",
                 e, msg ? msg : "unknown");
        return 0;
    }
    slot->stub = stub;
    slot->orig = orig;
    pthread_mutex_unlock(&g_install_mutex);

    const char* modeName = mode == MODE_CONST ? "Const"
                         : (mode == MODE_LOG ? "Log" : "Arg");
    if (mode == MODE_CONST) {
        snprintf(out, outSize,
                 "OK|تم تثبيت Hook أصلي على %s\nالنمط: Const — القيمة الثابتة: %s",
                 slot->name, value ? value : "(void)");
    } else if (mode == MODE_LOG) {
        snprintf(out, outSize,
                 "OK|تم تثبيت Hook أصلي على %s\nالنمط: Log — أول %d نداء تظهر في النتيجة",
                 slot->name, MAX_CALL_LOGS);
    } else {
        snprintf(out, outSize,
                 "OK|تم تثبيت Hook أصلي على %s\nالنمط: Arg — %s",
                 slot->name, slot->argDesc);
    }
    (void)modeName;
    LOGI("installed hook %s at %p mode=%d ret=%d", slot->name, target, mode, retType);
    return 1;
}

// ---------- IL2CPP symbol resolution ----------

struct Il2CppApi {
    int loaded;
    void* handle;
    void* (*domain_get)(void);
    void** (*domain_get_assemblies)(const void*, size_t*);
    void* (*assembly_get_image)(const void*);
    void* (*class_from_name)(const void*, const char*, const char*);
    const void* (*class_get_methods)(void*, void**);
    const char* (*method_get_name)(const void*);
    int (*method_get_param_count)(const void*);
    const void* (*method_get_param)(const void*, uint32_t);
    const void* (*method_get_return_type)(const void*);
    int (*type_get_type)(const void*);
    uint32_t (*method_get_flags)(const void*, uint32_t*);
};

static Il2CppApi g_il2cpp;
static pthread_mutex_t g_il2cpp_mutex = PTHREAD_MUTEX_INITIALIZER;

static void* resolveShadowSym(void* handle, const char* name) {
    if (handle == NULL) return NULL;
    void* p = shadowhook_dlsym(handle, name);
    if (p == NULL) p = shadowhook_dlsym_dynsym(handle, name);
    if (p == NULL) p = dlsym(handle, name);
    return p;
}

static int ensureIl2cpp(char* err, size_t errSize) {
    pthread_mutex_lock(&g_il2cpp_mutex);
    if (g_il2cpp.loaded) {
        pthread_mutex_unlock(&g_il2cpp_mutex);
        return 1;
    }
    void* h = shadowhook_dlopen("libil2cpp.so");
    if (h == NULL) h = dlopen("libil2cpp.so", RTLD_NOW);
    if (h == NULL) {
        pthread_mutex_unlock(&g_il2cpp_mutex);
        if (err != NULL && errSize > 0) {
            snprintf(err, errSize,
                     "libil2cpp.so غير محمّلة في هذه العملية (افتح لعبة Unity أولاً)");
        }
        return 0;
    }
    memset(&g_il2cpp, 0, sizeof(g_il2cpp));
    g_il2cpp.handle = h;
    g_il2cpp.domain_get = (void* (*)(void))resolveShadowSym(h, "il2cpp_domain_get");
    g_il2cpp.domain_get_assemblies = (void** (*)(const void*, size_t*))
            resolveShadowSym(h, "il2cpp_domain_get_assemblies");
    g_il2cpp.assembly_get_image = (void* (*)(const void*))
            resolveShadowSym(h, "il2cpp_assembly_get_image");
    g_il2cpp.class_from_name = (void* (*)(const void*, const char*, const char*))
            resolveShadowSym(h, "il2cpp_class_from_name");
    g_il2cpp.class_get_methods = (const void* (*)(void*, void**))
            resolveShadowSym(h, "il2cpp_class_get_methods");
    g_il2cpp.method_get_name = (const char* (*)(const void*))
            resolveShadowSym(h, "il2cpp_method_get_name");
    g_il2cpp.method_get_param_count = (int (*)(const void*))
            resolveShadowSym(h, "il2cpp_method_get_param_count");
    g_il2cpp.method_get_param = (const void* (*)(const void*, uint32_t))
            resolveShadowSym(h, "il2cpp_method_get_param");
    g_il2cpp.method_get_return_type = (const void* (*)(const void*))
            resolveShadowSym(h, "il2cpp_method_get_return_type");
    g_il2cpp.type_get_type = (int (*)(const void*))
            resolveShadowSym(h, "il2cpp_type_get_type");
    g_il2cpp.method_get_flags = (uint32_t (*)(const void*, uint32_t*))
            resolveShadowSym(h, "il2cpp_method_get_flags");

    if (g_il2cpp.domain_get == NULL || g_il2cpp.domain_get_assemblies == NULL
            || g_il2cpp.assembly_get_image == NULL
            || g_il2cpp.class_from_name == NULL
            || g_il2cpp.class_get_methods == NULL
            || g_il2cpp.method_get_name == NULL
            || g_il2cpp.method_get_param_count == NULL
            || g_il2cpp.method_get_param == NULL
            || g_il2cpp.method_get_return_type == NULL
            || g_il2cpp.type_get_type == NULL) {
        pthread_mutex_unlock(&g_il2cpp_mutex);
        if (err != NULL && errSize > 0) {
            snprintf(err, errSize,
                     "دوال IL2CPP المطلوبة غير موجودة في libil2cpp.so (قد تكون اللعبة محمية)");
        }
        return 0;
    }
    g_il2cpp.loaded = 1;
    pthread_mutex_unlock(&g_il2cpp_mutex);
    return 1;
}

static const char* typeKindName(int t) {
    switch (t) {
        case 0x01: return "void";
        case 0x02: return "bool";
        case 0x03: return "char";
        case 0x04: return "sbyte";
        case 0x05: return "byte";
        case 0x06: return "short";
        case 0x07: return "ushort";
        case 0x08: return "int";
        case 0x09: return "uint";
        case 0x0a: return "long";
        case 0x0b: return "ulong";
        case 0x0c: return "float";
        case 0x0d: return "double";
        case 0x0e: return "string";
        case 0x0f: return "ptr";
        case 0x10: return "ref";
        case 0x11: return "struct";
        case 0x12: return "class";
        case 0x13: return "var";
        case 0x14: return "array";
        case 0x15: return "generic";
        case 0x16: return "typedref";
        case 0x18: return "intptr";
        case 0x19: return "uintptr";
        case 0x1b: return "fnptr";
        case 0x1c: return "object";
        case 0x1d: return "szarray";
        case 0x1e: return "mvar";
        default: return "unknown";
    }
}

static void* findClass(const char* fullName, char* outNs, size_t nsSize,
                       char* outName, size_t nameSize) {
    char buf[256];
    strncpy(buf, fullName, sizeof(buf) - 1);
    buf[sizeof(buf) - 1] = '\0';
    char* trimmed = trimInPlace(buf);
    if (*trimmed == '\0') return NULL;
    char* dot = strrchr(trimmed, '.');
    if (dot != NULL) {
        *dot = '\0';
        strncpy(outNs, trimmed, nsSize - 1);
        outNs[nsSize - 1] = '\0';
        strncpy(outName, dot + 1, nameSize - 1);
        outName[nameSize - 1] = '\0';
    } else {
        outNs[0] = '\0';
        strncpy(outName, trimmed, nameSize - 1);
        outName[nameSize - 1] = '\0';
    }
    if (outName[0] == '\0') return NULL;
    void* domain = g_il2cpp.domain_get();
    if (domain == NULL) return NULL;
    size_t count = 0;
    void** assemblies = g_il2cpp.domain_get_assemblies(domain, &count);
    if (assemblies == NULL) return NULL;
    for (size_t i = 0; i < count; i++) {
        void* asmPtr = assemblies[i];
        if (asmPtr == NULL) continue;
        void* image = g_il2cpp.assembly_get_image(asmPtr);
        if (image == NULL) continue;
        void* klass = g_il2cpp.class_from_name(image, outNs, outName);
        if (klass != NULL) return klass;
    }
    return NULL;
}

static void formatMethodSig(const void* method, char* out, size_t outSize) {
    const char* name = g_il2cpp.method_get_name(method);
    if (name == NULL) name = "?";
    int pc = g_il2cpp.method_get_param_count(method);
    if (pc < 0) pc = 0;
    size_t pos = (size_t)snprintf(out, outSize, "%s(", name);
    for (int i = 0; i < pc && pos + 24 < outSize; i++) {
        const void* pt = g_il2cpp.method_get_param(method, (uint32_t)i);
        int tk = pt ? g_il2cpp.type_get_type(pt) : 0;
        pos += (size_t)snprintf(out + pos, outSize - pos, "%s%s",
                                i > 0 ? "," : "", typeKindName(tk));
    }
    const void* rt = g_il2cpp.method_get_return_type(method);
    int rtk = rt ? g_il2cpp.type_get_type(rt) : 0;
    snprintf(out + (pos < outSize ? pos : outSize - 1),
             pos < outSize ? outSize - pos : 1, ") -> %s", typeKindName(rtk));
}

// ---------- JNI ----------

extern "C" JNIEXPORT jstring JNICALL
Java_com_orbit_menu_xposed_NativeBridge_nativeStatus(JNIEnv* env, jclass) {
    char shErr[180];
    int shOk = ensureShadowhook(shErr, sizeof(shErr));
    char ilErr[180];
    int ilOk = ensureIl2cpp(ilErr, sizeof(ilErr));
    int active = 0;
    int total = 0;
    for (int i = 0; i < MAX_HOOKS; i++) {
        if (g_slots[i].used) {
            active++;
            total += __atomic_load_n(&g_slots[i].callCount, __ATOMIC_RELAXED);
        }
    }
    char buf[RESULT_SIZE];
    snprintf(buf, sizeof(buf),
             "طبقة C++ الأصلية (arm64-v8a)\n"
             "ShadowHook: %s — %s\n"
             "IL2CPP: %s\n"
             "Hooks النشطة: %d/%d (نداءات مسجلة: %d)",
             shadowhook_get_version() ? shadowhook_get_version() : "?",
             shOk ? "جاهزة" : shErr,
             ilOk ? "libil2cpp.so جاهزة" : ilErr,
             active, MAX_HOOKS, total);
    return env->NewStringUTF(buf);
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_orbit_menu_xposed_NativeBridge_pollLog(JNIEnv* env, jclass) {
    char line[LOG_LINE];
    int has = 0;
    pthread_mutex_lock(&g_log_mutex);
    if (g_log_count > 0) {
        strncpy(line, g_logs[g_log_tail], LOG_LINE - 1);
        line[LOG_LINE - 1] = '\0';
        g_log_tail = (g_log_tail + 1) % MAX_LOGS;
        g_log_count--;
        has = 1;
    }
    pthread_mutex_unlock(&g_log_mutex);
    if (!has) return NULL;
    return env->NewStringUTF(line);
}

extern "C" JNIEXPORT jint JNICALL
Java_com_orbit_menu_xposed_NativeBridge_unhookAll(JNIEnv*, jclass) {
    int count = 0;
    pthread_mutex_lock(&g_install_mutex);
    for (int i = 0; i < MAX_HOOKS; i++) {
        if (g_slots[i].used) {
            if (g_slots[i].stub != NULL) {
                shadowhook_unhook(g_slots[i].stub);
            }
            memset(&g_slots[i], 0, sizeof(g_slots[i]));
            count++;
        }
    }
    pthread_mutex_unlock(&g_install_mutex);
    return count;
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_orbit_menu_xposed_NativeBridge_inspectIl2cpp(JNIEnv* env, jclass,
                                                       jstring jClass) {
    char className[256];
    copyJString(env, jClass, className, sizeof(className));
    char* clsTrim = trimInPlace(className);
    if (*clsTrim == '\0') return env->NewStringUTF("ERR|اسم الكلاس مطلوب");

    char err[200];
    if (!ensureIl2cpp(err, sizeof(err))) {
        char out[RESULT_SIZE];
        snprintf(out, sizeof(out), "ERR|%s", err);
        return env->NewStringUTF(out);
    }
    char ns[200], name[200];
    void* klass = findClass(clsTrim, ns, sizeof(ns), name, sizeof(name));
    if (klass == NULL) {
        char out[RESULT_SIZE];
        snprintf(out, sizeof(out),
                 "ERR|لم أجد الكلاس %s في صور IL2CPP المحمّلة", clsTrim);
        return env->NewStringUTF(out);
    }

    char* out = (char*)malloc(INSPECT_SIZE);
    if (out == NULL) return env->NewStringUTF("ERR|ذاكرة غير كافية");
    int pos = snprintf(out, INSPECT_SIZE, "OK|دوال الكلاس %s:\n", clsTrim);
    void* iter = NULL;
    const void* method = NULL;
    int count = 0;
    while ((method = g_il2cpp.class_get_methods(klass, &iter)) != NULL) {
        count++;
        if (count > 150) {
            pos += snprintf(out + pos, INSPECT_SIZE - pos, "... (اقتصر العرض)\n");
            break;
        }
        char sig[220];
        formatMethodSig(method, sig, sizeof(sig));
        int need = snprintf(out + pos, INSPECT_SIZE - pos, "  %s\n", sig);
        if (need < 0 || pos + need >= INSPECT_SIZE - 80) {
            snprintf(out + pos, INSPECT_SIZE - pos, "... (اقتصر العرض)\n");
            break;
        }
        pos += need;
    }
    if (count == 0) {
        snprintf(out + pos, INSPECT_SIZE - pos, "  (لا توجد دوال قابلة للعرض)\n");
    }
    jstring result = env->NewStringUTF(out);
    free(out);
    return result;
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_orbit_menu_xposed_NativeBridge_hookIl2cpp(JNIEnv* env, jclass,
                                                    jstring jClass,
                                                    jstring jMethod,
                                                    jint jArgCount,
                                                    jstring jMode,
                                                    jstring jArgIndex,
                                                    jstring jValue) {
    char className[256], methodName[200], modeStr[32], argIndexStr[32], valueStr[128];
    copyJString(env, jClass, className, sizeof(className));
    copyJString(env, jMethod, methodName, sizeof(methodName));
    copyJString(env, jMode, modeStr, sizeof(modeStr));
    copyJString(env, jArgIndex, argIndexStr, sizeof(argIndexStr));
    copyJString(env, jValue, valueStr, sizeof(valueStr));
    char* clsTrim = trimInPlace(className);
    char* mthTrim = trimInPlace(methodName);
    char* modeTrim = trimInPlace(modeStr);
    char* aiTrim = trimInPlace(argIndexStr);

    char out[RESULT_SIZE];
    if (*clsTrim == '\0' || *mthTrim == '\0') {
        return env->NewStringUTF("ERR|اسم الكلاس والدالة مطلوبان");
    }
    int mode = MODE_CONST;
    if (!parseMode(modeTrim, &mode)) {
        snprintf(out, sizeof(out), "ERR|نمط هوك غير معروف: %s", modeTrim);
        return env->NewStringUTF(out);
    }
    int argIdx = -1;
    if (mode == MODE_ARG) {
        if (*aiTrim == '\0') aiTrim = (char*)"0";
        char* end = NULL;
        long v = strtol(aiTrim, &end, 10);
        if (end == aiTrim || v < 0) {
            snprintf(out, sizeof(out), "ERR|رقم المعامل غير صالح: %s", aiTrim);
            return env->NewStringUTF(out);
        }
        argIdx = (int)v;
    }

    char err[200];
    if (!ensureIl2cpp(err, sizeof(err))) {
        snprintf(out, sizeof(out), "ERR|%s", err);
        return env->NewStringUTF(out);
    }
    char ns[200], name[200];
    void* klass = findClass(clsTrim, ns, sizeof(ns), name, sizeof(name));
    if (klass == NULL) {
        snprintf(out, sizeof(out),
                 "ERR|لم أجد الكلاس %s في صور IL2CPP المحمّلة", clsTrim);
        return env->NewStringUTF(out);
    }

    const void* matches[8];
    int matchCount = 0;
    void* iter = NULL;
    const void* method = NULL;
    while ((method = g_il2cpp.class_get_methods(klass, &iter)) != NULL) {
        const char* mn = g_il2cpp.method_get_name(method);
        if (mn == NULL || strcmp(mn, mthTrim) != 0) continue;
        int pc = g_il2cpp.method_get_param_count(method);
        if (jArgCount >= 0 && pc != (int)jArgCount) continue;
        if (matchCount < 8) matches[matchCount++] = method;
    }
    if (matchCount == 0) {
        if (jArgCount >= 0) {
            snprintf(out, sizeof(out),
                     "ERR|لم أجد الدالة %s بعدد معاملات %d في %s",
                     mthTrim, (int)jArgCount, clsTrim);
        } else {
            snprintf(out, sizeof(out),
                     "ERR|لم أجد الدالة %s في الكلاس %s", mthTrim, clsTrim);
        }
        return env->NewStringUTF(out);
    }
    if (matchCount > 1) {
        int pos = snprintf(out, sizeof(out),
                           "ERR|توجد عدة دوال بالاسم %s — حدد عدد المعاملات:\n",
                           mthTrim);
        for (int i = 0; i < matchCount && pos + 220 < RESULT_SIZE; i++) {
            char sig[220];
            formatMethodSig(matches[i], sig, sizeof(sig));
            pos += snprintf(out + pos, RESULT_SIZE - pos, "  %s\n", sig);
        }
        return env->NewStringUTF(out);
    }
    method = matches[0];
    int pc = g_il2cpp.method_get_param_count(method);
    if (pc < 0) pc = 0;

    const void* rt = g_il2cpp.method_get_return_type(method);
    int retKind = rt ? g_il2cpp.type_get_type(rt) : 0;
    int retType;
    if (retKind == 0x01) {
        retType = RET_VOID;
    } else if (retKind == 0x0c) {
        retType = RET_FLOAT;
    } else if (retKind == 0x0d) {
        retType = RET_DOUBLE;
    } else if (retKind == 0x11) {
        snprintf(out, sizeof(out),
                 "ERR|نوع إرجاع الدالة Struct غير مدعوم في الهوك الأصلي (%s)",
                 mthTrim);
        return env->NewStringUTF(out);
    } else {
        retType = RET_INT;
    }

    int isInstance = 1;
    if (g_il2cpp.method_get_flags != NULL) {
        uint32_t flags = g_il2cpp.method_get_flags(method, NULL);
        isInstance = ((flags & 0x0010u) == 0) ? 1 : 0; // METHOD_ATTRIBUTE_STATIC
    }
    int intCount = isInstance ? 1 : 0; // 'this' occupies x0 for instance methods
    int fpCount = 0;
    int targetIsFp = 0;
    int targetReg = -1;
    int targetArgType = ARG_TYPE_INT;

    if (mode == MODE_ARG) {
        if (argIdx < 0 || argIdx >= pc) {
            snprintf(out, sizeof(out),
                     "ERR|رقم المعامل %d خارج النطاق (عدد المعاملات %d)",
                     argIdx, pc);
            return env->NewStringUTF(out);
        }
    }
    for (int i = 0; i < pc; i++) {
        const void* pt = g_il2cpp.method_get_param(method, (uint32_t)i);
        int tk = pt ? g_il2cpp.type_get_type(pt) : 0;
        int isFp = (tk == 0x0c || tk == 0x0d) ? 1 : 0;
        if (mode == MODE_ARG && i == argIdx) {
            targetIsFp = isFp;
            targetReg = isFp ? fpCount : intCount;
            targetArgType = (tk == 0x0c) ? ARG_TYPE_FLOAT
                          : (tk == 0x0d ? ARG_TYPE_DOUBLE : ARG_TYPE_INT);
        }
        if (isFp) fpCount++;
        else intCount++;
    }
    if (mode != MODE_CONST && (intCount > 8 || fpCount > 8)) {
        snprintf(out, sizeof(out),
                 "ERR|الدالة تستخدم %d معاملات Integer و %d Floating؛ "
                 "الحد المدعوم 8 لكل نوع في نمط %s",
                 intCount, fpCount, mode == MODE_LOG ? "Log" : "Arg");
        return env->NewStringUTF(out);
    }

    // MethodInfo::methodPointer is the first pointer-sized field.
    uintptr_t methodPointer = 0;
    memcpy(&methodPointer, method, sizeof(methodPointer));
    if (methodPointer == 0) {
        snprintf(out, sizeof(out),
                 "ERR|عنوان تنفيذ الدالة فارغ (MethodInfo.methodPointer = 0)");
        return env->NewStringUTF(out);
    }

    char display[256];
    if (ns[0] != '\0') {
        snprintf(display, sizeof(display), "%s.%s::%s", ns, name, mthTrim);
    } else {
        snprintf(display, sizeof(display), "%s::%s", name, mthTrim);
    }
    char res[RESULT_SIZE];
    installAt((void*)methodPointer, display, mode, retType, valueStr,
              targetIsFp, targetReg, targetArgType, res, sizeof(res));
    return env->NewStringUTF(res);
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_orbit_menu_xposed_NativeBridge_hookSymbol(JNIEnv* env, jclass,
                                                    jstring jLib,
                                                    jstring jSymbol,
                                                    jstring jMode,
                                                    jstring jRetType,
                                                    jstring jArgType,
                                                    jstring jArgIndex,
                                                    jstring jValue) {
    char lib[160], symbol[200], modeStr[32], retStr[32], argTypeStr[32],
            argIndexStr[32], valueStr[128];
    copyJString(env, jLib, lib, sizeof(lib));
    copyJString(env, jSymbol, symbol, sizeof(symbol));
    copyJString(env, jMode, modeStr, sizeof(modeStr));
    copyJString(env, jRetType, retStr, sizeof(retStr));
    copyJString(env, jArgType, argTypeStr, sizeof(argTypeStr));
    copyJString(env, jArgIndex, argIndexStr, sizeof(argIndexStr));
    copyJString(env, jValue, valueStr, sizeof(valueStr));
    char* libTrim = trimInPlace(lib);
    char* symTrim = trimInPlace(symbol);
    char* modeTrim = trimInPlace(modeStr);
    char* retTrim = trimInPlace(retStr);
    char* argTypeTrim = trimInPlace(argTypeStr);
    char* aiTrim = trimInPlace(argIndexStr);

    char out[RESULT_SIZE];
    if (*libTrim == '\0') strcpy(libTrim, "libil2cpp.so");
    if (*symTrim == '\0') return env->NewStringUTF("ERR|اسم الرمز (Symbol) مطلوب");
    int mode = MODE_CONST;
    if (!parseMode(modeTrim, &mode)) {
        snprintf(out, sizeof(out), "ERR|نمط هوك غير معروف: %s", modeTrim);
        return env->NewStringUTF(out);
    }
    int retType = RET_INT;
    if (mode == MODE_CONST && !parseRetType(retTrim, &retType)) {
        snprintf(out, sizeof(out), "ERR|نوع الإرجاع غير معروف: %s", retTrim);
        return env->NewStringUTF(out);
    }
    int argType = ARG_TYPE_INT;
    if (mode == MODE_ARG && !parseArgType(argTypeTrim, &argType)) {
        snprintf(out, sizeof(out), "ERR|نوع المعامل غير معروف: %s", argTypeTrim);
        return env->NewStringUTF(out);
    }
    int argReg = 0;
    if (mode == MODE_ARG) {
        if (*aiTrim == '\0') aiTrim = (char*)"0";
        char* end = NULL;
        long v = strtol(aiTrim, &end, 10);
        if (end == aiTrim || v < 0 || v > 7) {
            snprintf(out, sizeof(out),
                     "ERR|سجل المعامل يجب أن يكون بين 0 و 7 (المطلوب %s)", aiTrim);
            return env->NewStringUTF(out);
        }
        argReg = (int)v;
    }

    char shErr[180];
    if (!ensureShadowhook(shErr, sizeof(shErr))) {
        snprintf(out, sizeof(out), "ERR|%s", shErr);
        return env->NewStringUTF(out);
    }
    void* handle = shadowhook_dlopen(libTrim);
    if (handle == NULL) handle = dlopen(libTrim, RTLD_NOW);
    if (handle == NULL) {
        snprintf(out, sizeof(out),
                 "ERR|تعذر فتح المكتبة %s (هل هي محمّلة داخل اللعبة؟)", libTrim);
        return env->NewStringUTF(out);
    }
    void* addr = resolveShadowSym(handle, symTrim);
    if (addr == NULL) {
        snprintf(out, sizeof(out),
                 "ERR|لم أجد الرمز %s في %s", symTrim, libTrim);
        return env->NewStringUTF(out);
    }
    char display[256];
    snprintf(display, sizeof(display), "%s!%s", libTrim, symTrim);
    char res[RESULT_SIZE];
    installAt(addr, display, mode, retType, valueStr,
              argType != ARG_TYPE_INT, argReg, argType, res, sizeof(res));
    return env->NewStringUTF(res);
}

JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM* vm, void*) {
    LOGI("orbitnative loaded, shadowhook=%s", shadowhook_get_version());
    (void)vm;
    return JNI_VERSION_1_6;
}
