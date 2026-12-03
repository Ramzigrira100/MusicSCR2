import React, { useMemo, useState } from 'react';
import {
  Check,
  Code2,
  Copy,
  Download,
  FileCode2,
  FolderOpen,
  Search,
  Smartphone,
  SlidersHorizontal,
  Box,
} from 'lucide-react';
import { GodotHeroineViewport } from './components/GodotHeroineViewport';
import {
  downloadGodotProjectZip,
  generateGodotProjectFiles,
} from './godot/godotProjectFiles';
import {
  AndroidQuality,
  ARMOR_PALETTES,
  ArmorTheme,
  DEFAULT_CONFIG,
  GodotFileEntry,
  GodotProjectConfig,
  HAIR_COLORS,
  HairStyle,
  HeroineClass,
  SKIN_TONES,
} from './godot/types';

type ActiveView = 'viewport' | 'files' | 'customize' | 'android_guide';

export default function App() {
  const [config, setConfig] = useState<GodotProjectConfig>(DEFAULT_CONFIG);
  const [activeView, setActiveView] = useState<ActiveView>('viewport');
  const [selectedFilePath, setSelectedFilePath] = useState<string>('scripts/character/RealisticFemaleBuilder.gd');
  const [fileQuery, setFileQuery] = useState<string>('');
  const [categoryFilter, setCategoryFilter] = useState<'all' | GodotFileEntry['category']>('all');
  const [downloading, setDownloading] = useState<boolean>(false);
  const [downloadStatus, setDownloadStatus] = useState<string | null>(null);
  const [copiedPath, setCopiedPath] = useState<string | null>(null);

  const projectFiles = useMemo(() => generateGodotProjectFiles(config), [config]);

  const filteredFiles = useMemo(() => {
    return projectFiles.filter((f) => {
      const matchCat = categoryFilter === 'all' || f.category === categoryFilter;
      const q = fileQuery.trim().toLowerCase();
      const matchSearch =
        !q ||
        f.path.toLowerCase().includes(q) ||
        f.summaryAr.toLowerCase().includes(q);
      return matchCat && matchSearch;
    });
  }, [projectFiles, categoryFilter, fileQuery]);

  const activeFile = useMemo(
    () => projectFiles.find((f) => f.path === selectedFilePath) || projectFiles[0],
    [projectFiles, selectedFilePath]
  );

  const handleDownloadZip = async () => {
    if (downloading) return;
    setDownloading(true);
    setDownloadStatus(null);
    try {
      await downloadGodotProjectZip(config);
      setDownloadStatus('تم تجهيز وتحميل حزمة مشروع Godot 4.7.2 للأندرويد بنجاح.');
    } catch {
      setDownloadStatus('تعذر إنشاء ملف الضغط، يرجى المحاولة مرة أخرى.');
    } finally {
      setDownloading(false);
    }
  };

  const handleCopyFile = async (file: GodotFileEntry) => {
    try {
      await navigator.clipboard.writeText(file.content);
      setCopiedPath(file.path);
      window.setTimeout(() => setCopiedPath(null), 1800);
    } catch {
      // Clipboard fallback ignored silently
    }
  };

  const navItems: Array<{ id: ActiveView; label: string }> = [
    { id: 'viewport', label: 'معاينة البطلة 3D' },
    { id: 'files', label: 'ملفات Godot' },
    { id: 'customize', label: 'تخصيص الشخصية' },
    { id: 'android_guide', label: 'دليل الأندرويد' },
  ];

  return (
    <div className="min-h-screen flex flex-col bg-[#0B0F17] text-slate-100">
      {/* Strict 3-Zone Top Bar Contract */}
      <header className="sticky top-0 z-30 border-b border-slate-800 bg-[#0B0F17]/95">
        <div className="mx-auto flex max-w-[1440px] items-center justify-between gap-8 px-6 py-3.5">
          {/* Zone 1: Single-element Brand Wordmark */}
          <span className="text-lg font-bold tracking-tight text-white whitespace-nowrap shrink-0">
            Ashen Valence
          </span>

          {/* Zone 2: Concise single-line navigation links */}
          <nav className="hidden md:flex items-center gap-6 text-sm font-medium">
            {navItems.map((item) => (
              <button
                key={item.id}
                type="button"
                onClick={() => setActiveView(item.id)}
                className={`py-1 transition-colors whitespace-nowrap shrink-0 border-b-2 ${
                  activeView === item.id
                    ? 'border-amber-500 text-white'
                    : 'border-transparent text-slate-400 hover:text-slate-200'
                }`}
              >
                {item.label}
              </button>
            ))}
          </nav>

          {/* Zone 3: 1 Primary CTA */}
          <div className="shrink-0">
            <button
              type="button"
              onClick={handleDownloadZip}
              disabled={downloading}
              className="inline-flex items-center gap-2 rounded-lg bg-amber-500 px-4 py-2 text-xs font-semibold text-slate-950 transition-colors hover:bg-amber-400 disabled:opacity-60 whitespace-nowrap shrink-0"
            >
              <Download className="h-4 w-4" />
              <span>{downloading ? 'جارٍ التجهيز...' : 'تحميل مشروع Godot (.ZIP)'}</span>
            </button>
          </div>
        </div>

        {/* Mobile view switcher */}
        <div className="flex md:hidden items-center gap-2 overflow-x-auto border-t border-slate-800/80 px-4 py-2">
          {navItems.map((item) => (
            <button
              key={item.id}
              type="button"
              onClick={() => setActiveView(item.id)}
              className={`rounded-md px-3 py-1.5 text-xs font-medium whitespace-nowrap shrink-0 ${
                activeView === item.id
                  ? 'bg-amber-500 text-slate-950 font-semibold'
                  : 'text-slate-300 bg-slate-900'
              }`}
            >
              {item.label}
            </button>
          ))}
        </div>
      </header>

      {/* Main Content Container */}
      <main className="mx-auto w-full max-w-[1440px] flex-1 px-4 py-6 sm:px-6">
        {/* Clean Unboxed Metadata Strip */}
        <div className="mb-6 flex flex-wrap items-center justify-between gap-4 border-b border-slate-800/80 pb-5">
          <div>
            <h1 className="text-2xl sm:text-3xl font-bold tracking-tight text-white">
              مشروع لعبة RPG ثلاثية الأبعاد للأندرويد على محرك Godot 4.7.2
            </h1>
            <div className="mt-2 flex flex-wrap items-center gap-2 text-xs text-slate-400">
              <span>Godot Engine 4.7.2 Mobile</span>
              <span aria-hidden="true">·</span>
              <span>أندرويد APK مباشر (بدون ويب)</span>
              <span aria-hidden="true">·</span>
              <span className="font-mono tabular-nums">{projectFiles.length} ملفاً جاهزاً للاستيراد</span>
              <span aria-hidden="true">·</span>
              <span>شخصية أنثوية واقعية PBR + تحكم لمس متعدد</span>
            </div>
          </div>

          {downloadStatus && (
            <div className="rounded-md border border-slate-700 bg-[#111826] px-3.5 py-2 text-xs text-amber-300">
              {downloadStatus}
            </div>
          )}
        </div>

        {/* VIEW 1: 3D Heroine & Sanctuary Inspector + Quick Character Customizer */}
        {activeView === 'viewport' && (
          <div className="grid grid-cols-1 lg:grid-cols-12 gap-6 items-stretch">
            <div className="lg:col-span-8 flex flex-col">
              <GodotHeroineViewport config={config} />
            </div>

            <aside className="lg:col-span-4 flex flex-col justify-between rounded-lg border border-slate-800 bg-[#111826] p-5">
              <div className="space-y-5">
                <div>
                  <h2 className="text-base font-semibold text-white">
                    مواصفات البطلة والمشروع المصدَّر
                  </h2>
                  <p className="mt-1 text-xs leading-relaxed text-slate-400">
                    هذه المعاينة تعرض النموذج ثلاثي الأبعاد والهيكل العظمي المبرمج في GDScript داخل Godot 4.7، وأي تعديل هنا يُحفظ مباشرة في حزمة الأندرويد.
                  </p>
                </div>

                {/* Skin Tone Swatches */}
                <div>
                  <label className="block text-xs font-medium text-slate-300 mb-2">
                    درجة البشرة الواقعية (Subsurface Scattering)
                  </label>
                  <div className="grid grid-cols-4 gap-2">
                    {SKIN_TONES.map((tone) => (
                      <button
                        key={tone.id}
                        type="button"
                        onClick={() => setConfig((c) => ({ ...c, skinTone: tone.hex }))}
                        className={`flex flex-col items-center gap-1.5 rounded-md border p-2 text-[11px] transition-colors ${
                          config.skinTone === tone.hex
                            ? 'border-amber-500 bg-slate-800/80 text-white'
                            : 'border-slate-800 bg-[#0B0F17] text-slate-400 hover:border-slate-700'
                        }`}
                      >
                        <span
                          className="h-5 w-5 rounded-full border border-white/20"
                          style={{ backgroundColor: tone.hex }}
                        />
                        <span className="truncate max-w-full">{tone.labelAr}</span>
                      </button>
                    ))}
                  </div>
                </div>

                {/* Hair Color Swatches */}
                <div>
                  <label className="block text-xs font-medium text-slate-300 mb-2">
                    لون الشعر
                  </label>
                  <div className="grid grid-cols-5 gap-2">
                    {HAIR_COLORS.map((hc) => (
                      <button
                        key={hc.id}
                        type="button"
                        title={hc.labelAr}
                        onClick={() => setConfig((c) => ({ ...c, hairColor: hc.hex }))}
                        className={`flex flex-col items-center gap-1 rounded-md border p-1.5 text-[11px] transition-colors ${
                          config.hairColor === hc.hex
                            ? 'border-amber-500 bg-slate-800/80 text-white'
                            : 'border-slate-800 bg-[#0B0F17] text-slate-400 hover:border-slate-700'
                        }`}
                      >
                        <span
                          className="h-4 w-4 rounded-full border border-white/20"
                          style={{ backgroundColor: hc.hex }}
                        />
                        <span className="truncate max-w-full">{hc.labelAr.split(' ')[0]}</span>
                      </button>
                    ))}
                  </div>
                </div>

                {/* Hair Style */}
                <div>
                  <label className="block text-xs font-medium text-slate-300 mb-2">
                    تسريحة الشعر المتدفق
                  </label>
                  <div className="grid grid-cols-3 gap-2">
                    {(
                      [
                        { id: 'long_wavy', label: 'طويل مموج' },
                        { id: 'high_ponytail', label: 'ذيل حصان' },
                        { id: 'braided_crown', label: 'قصير طبقات' },
                      ] as Array<{ id: HairStyle; label: string }>
                    ).map((st) => (
                      <button
                        key={st.id}
                        type="button"
                        onClick={() => setConfig((c) => ({ ...c, hairStyle: st.id }))}
                        className={`rounded-md border px-2 py-2 text-xs font-medium transition-colors whitespace-nowrap ${
                          config.hairStyle === st.id
                            ? 'border-amber-500 bg-amber-500/15 text-amber-300'
                            : 'border-slate-800 bg-[#0B0F17] text-slate-300 hover:border-slate-700'
                        }`}
                      >
                        {st.label}
                      </button>
                    ))}
                  </div>
                </div>

                {/* Armor Theme */}
                <div>
                  <label className="block text-xs font-medium text-slate-300 mb-2">
                    طقم الدرع والسلاح
                  </label>
                  <div className="grid grid-cols-2 gap-2">
                    {(Object.keys(ARMOR_PALETTES) as ArmorTheme[]).map((key) => {
                      const pal = ARMOR_PALETTES[key];
                      return (
                        <button
                          key={key}
                          type="button"
                          onClick={() => setConfig((c) => ({ ...c, armorTheme: key }))}
                          className={`flex items-center gap-2 rounded-md border px-3 py-2 text-right text-xs transition-colors ${
                            config.armorTheme === key
                              ? 'border-amber-500 bg-slate-800 text-white'
                              : 'border-slate-800 bg-[#0B0F17] text-slate-300 hover:border-slate-700'
                          }`}
                        >
                          <span
                            className="h-3.5 w-3.5 shrink-0 rounded-sm border border-white/20"
                            style={{ backgroundColor: pal.primary }}
                          />
                          <span className="truncate">{pal.labelAr}</span>
                        </button>
                      );
                    })}
                  </div>
                </div>
              </div>

              <div className="mt-6 pt-4 border-t border-slate-800 flex items-center justify-between gap-3">
                <button
                  type="button"
                  onClick={() => setActiveView('files')}
                  className="inline-flex items-center gap-1.5 rounded-md border border-slate-700 bg-[#0B0F17] px-3 py-2 text-xs font-medium text-slate-200 hover:bg-slate-800 whitespace-nowrap"
                >
                  <Code2 className="h-3.5 w-3.5" />
                  <span>تصفح كود GDScript</span>
                </button>
                <button
                  type="button"
                  onClick={() => setActiveView('android_guide')}
                  className="inline-flex items-center gap-1.5 rounded-md border border-slate-700 bg-[#0B0F17] px-3 py-2 text-xs font-medium text-slate-200 hover:bg-slate-800 whitespace-nowrap"
                >
                  <Smartphone className="h-3.5 w-3.5" />
                  <span>طريقة الفتح في أندرويد</span>
                </button>
              </div>
            </aside>
          </div>
        )}

        {/* VIEW 2: Godot Project Tree & Code Explorer */}
        {activeView === 'files' && (
          <div className="grid grid-cols-1 lg:grid-cols-12 gap-6">
            {/* Sidebar File List */}
            <div className="lg:col-span-4 rounded-lg border border-slate-800 bg-[#111826] p-4 flex flex-col max-h-[680px]">
              <div className="relative mb-3">
                <Search className="pointer-events-none absolute right-3 top-2.5 h-4 w-4 text-slate-500" />
                <input
                  type="text"
                  value={fileQuery}
                  onChange={(e) => setFileQuery(e.target.value)}
                  placeholder="ابحث في ملفات المشروع..."
                  className="w-full rounded-md border border-slate-700 bg-[#0B0F17] pr-9 pl-3 py-2 text-xs text-slate-200 placeholder:text-slate-500 focus:border-amber-500 focus:outline-none"
                />
              </div>

              <div className="mb-3 flex flex-wrap gap-1 p-1 rounded-md bg-[#0B0F17]">
                {(
                  [
                    { id: 'all', label: 'الكل' },
                    { id: 'script', label: 'GDScript' },
                    { id: 'scene', label: 'TSCN' },
                    { id: 'shader', label: 'Shaders' },
                    { id: 'config', label: 'إعدادات' },
                  ] as Array<{ id: 'all' | GodotFileEntry['category']; label: string }>
                ).map((tab) => (
                  <button
                    key={tab.id}
                    type="button"
                    onClick={() => setCategoryFilter(tab.id)}
                    className={`rounded px-2.5 py-1 text-[11px] font-medium transition-colors whitespace-nowrap ${
                      categoryFilter === tab.id
                        ? 'bg-slate-800 text-white'
                        : 'text-slate-400 hover:text-slate-200'
                    }`}
                  >
                    {tab.label}
                  </button>
                ))}
              </div>

              <div className="flex-1 overflow-y-auto divide-y divide-slate-800/70">
                {filteredFiles.map((file) => {
                  const isSel = activeFile.path === file.path;
                  return (
                    <button
                      key={file.path}
                      type="button"
                      onClick={() => setSelectedFilePath(file.path)}
                      className={`w-full text-right px-3 py-2.5 transition-colors flex flex-col gap-0.5 ${
                        isSel ? 'bg-amber-500/10' : 'hover:bg-slate-800/40'
                      }`}
                    >
                      <div className="flex items-center justify-between gap-2">
                        <span
                          dir="ltr"
                          className={`font-mono text-xs truncate ${
                            isSel ? 'text-amber-300 font-semibold' : 'text-slate-200'
                          }`}
                        >
                          {file.path}
                        </span>
                        <FileCode2 className="h-3.5 w-3.5 shrink-0 text-slate-500" />
                      </div>
                      <span className="text-[11px] text-slate-400 line-clamp-1">
                        {file.summaryAr}
                      </span>
                    </button>
                  );
                })}
                {filteredFiles.length === 0 && (
                  <div className="py-10 text-center text-xs text-slate-500">
                    لا توجد ملفات مطابقة لبحثك.
                  </div>
                )}
              </div>
            </div>

            {/* Code Viewer */}
            <div className="lg:col-span-8 rounded-lg border border-slate-800 bg-[#111826] flex flex-col max-h-[680px]">
              <div className="flex flex-wrap items-center justify-between gap-3 border-b border-slate-800 px-4 py-3">
                <div>
                  <div dir="ltr" className="font-mono text-sm font-semibold text-white">
                    res://{activeFile.path}
                  </div>
                  <div className="mt-0.5 text-xs text-slate-400">{activeFile.summaryAr}</div>
                </div>
                <button
                  type="button"
                  onClick={() => handleCopyFile(activeFile)}
                  className="inline-flex items-center gap-1.5 rounded-md border border-slate-700 bg-[#0B0F17] px-3 py-1.5 text-xs font-medium text-slate-200 hover:bg-slate-800 whitespace-nowrap"
                >
                  {copiedPath === activeFile.path ? (
                    <>
                      <Check className="h-3.5 w-3.5 text-emerald-400" />
                      <span>تم النسخ</span>
                    </>
                  ) : (
                    <>
                      <Copy className="h-3.5 w-3.5" />
                      <span>نسخ الكود</span>
                    </>
                  )}
                </button>
              </div>
              <pre
                dir="ltr"
                className="flex-1 overflow-auto p-4 text-xs leading-6 text-slate-200 font-mono bg-[#0B0F17] rounded-b-lg"
              >
                <code>{activeFile.content}</code>
              </pre>
            </div>
          </div>
        )}

        {/* VIEW 3: Full RPG & Android Project Customizer */}
        {activeView === 'customize' && (
          <div className="grid grid-cols-1 md:grid-cols-2 gap-6">
            <section className="rounded-lg border border-slate-800 bg-[#111826] p-6 space-y-5">
              <div className="flex items-center gap-2 text-white">
                <SlidersHorizontal className="h-4 w-4 text-amber-400" />
                <h2 className="text-base font-semibold">إعدادات حزمة Android والمحرك</h2>
              </div>

              <div>
                <label className="block text-xs font-medium text-slate-300 mb-1.5">
                  اسم المشروع (Project Name)
                </label>
                <input
                  type="text"
                  dir="ltr"
                  value={config.projectName}
                  onChange={(e) => setConfig((c) => ({ ...c, projectName: e.target.value }))}
                  className="w-full rounded-md border border-slate-700 bg-[#0B0F17] px-3 py-2 text-sm text-white focus:border-amber-500 focus:outline-none"
                />
              </div>

              <div>
                <label className="block text-xs font-medium text-slate-300 mb-1.5">
                  معرّف حزمة أندرويد (Android Package ID)
                </label>
                <input
                  type="text"
                  dir="ltr"
                  value={config.packageId}
                  onChange={(e) => setConfig((c) => ({ ...c, packageId: e.target.value }))}
                  className="w-full rounded-md border border-slate-700 bg-[#0B0F17] px-3 py-2 font-mono text-sm text-white focus:border-amber-500 focus:outline-none"
                />
              </div>

              <div>
                <label className="block text-xs font-medium text-slate-300 mb-1.5">
                  مستوى الرسوميات الافتراضي لأجهزة أندرويد
                </label>
                <div className="grid grid-cols-3 gap-2">
                  {(
                    [
                      { id: 'battery_saver', label: 'أداء عالٍ (اقتصادي)' },
                      { id: 'mobile_balanced', label: 'متوازن Vulkan' },
                      { id: 'mobile_high', label: 'دقة فائقة MSAA' },
                    ] as Array<{ id: AndroidQuality; label: string }>
                  ).map((q) => (
                    <button
                      key={q.id}
                      type="button"
                      onClick={() => setConfig((c) => ({ ...c, androidQuality: q.id }))}
                      className={`rounded-md border px-3 py-2 text-xs font-medium transition-colors ${
                        config.androidQuality === q.id
                          ? 'border-amber-500 bg-amber-500/15 text-amber-300'
                          : 'border-slate-800 bg-[#0B0F17] text-slate-300 hover:border-slate-700'
                      }`}
                    >
                      {q.label}
                    </button>
                  ))}
                </div>
              </div>

              <div>
                <label className="block text-xs font-medium text-slate-300 mb-1.5">
                  لغة واجهة اللعبة (HUD) الافتراضية
                </label>
                <div className="grid grid-cols-2 gap-2">
                  <button
                    type="button"
                    onClick={() => setConfig((c) => ({ ...c, defaultLanguage: 'ar' }))}
                    className={`rounded-md border px-3 py-2 text-xs font-medium ${
                      config.defaultLanguage === 'ar'
                        ? 'border-amber-500 bg-amber-500/15 text-amber-300'
                        : 'border-slate-800 bg-[#0B0F17] text-slate-300'
                    }`}
                  >
                    العربية
                  </button>
                  <button
                    type="button"
                    onClick={() => setConfig((c) => ({ ...c, defaultLanguage: 'en' }))}
                    className={`rounded-md border px-3 py-2 text-xs font-medium ${
                      config.defaultLanguage === 'en'
                        ? 'border-amber-500 bg-amber-500/15 text-amber-300'
                        : 'border-slate-800 bg-[#0B0F17] text-slate-300'
                    }`}
                  >
                    English
                  </button>
                </div>
              </div>
            </section>

            <section className="rounded-lg border border-slate-800 bg-[#111826] p-6 space-y-5">
              <div className="flex items-center gap-2 text-white">
                <Box className="h-4 w-4 text-amber-400" />
                <h2 className="text-base font-semibold">فئة البطلة وخصائص الـ RPG</h2>
              </div>

              <div>
                <label className="block text-xs font-medium text-slate-300 mb-1.5">
                  اسم البطلة داخل اللعبة
                </label>
                <input
                  type="text"
                  value={config.heroineName}
                  onChange={(e) => setConfig((c) => ({ ...c, heroineName: e.target.value }))}
                  className="w-full rounded-md border border-slate-700 bg-[#0B0F17] px-3 py-2 text-sm text-white focus:border-amber-500 focus:outline-none"
                />
              </div>

              <div>
                <label className="block text-xs font-medium text-slate-300 mb-1.5">
                  التخصص القتالي (Class)
                </label>
                <div className="grid grid-cols-1 gap-2">
                  {(
                    [
                      {
                        id: 'blade_dancer',
                        title: 'راقصة النصل (Blade Dancer)',
                        desc: 'توازن عالٍ: صحة 130 · هجوم 24 · ضربة حرجة 22%',
                      },
                      {
                        id: 'arcane_warden',
                        title: 'حارسة السحر (Arcane Warden)',
                        desc: 'مانا مرتفعة 140 · هجمات موجات سحرية متكررة',
                      },
                      {
                        id: 'shadow_hunter',
                        title: 'صائدة الظلال (Shadow Hunter)',
                        desc: 'لياقة 135 لتفادي سريع · ضربة حرجة 28%',
                      },
                    ] as Array<{ id: HeroineClass; title: string; desc: string }>
                  ).map((cls) => (
                    <button
                      key={cls.id}
                      type="button"
                      onClick={() => setConfig((c) => ({ ...c, heroineClass: cls.id }))}
                      className={`rounded-md border p-3 text-right transition-colors ${
                        config.heroineClass === cls.id
                          ? 'border-amber-500 bg-amber-500/10'
                          : 'border-slate-800 bg-[#0B0F17] hover:border-slate-700'
                      }`}
                    >
                      <div className="text-xs font-semibold text-white">{cls.title}</div>
                      <div className="mt-1 text-[11px] text-slate-400">{cls.desc}</div>
                    </button>
                  ))}
                </div>
              </div>

              <div>
                <label className="block text-xs font-medium text-slate-300 mb-1.5">
                  مستوى البداية: <span className="font-mono text-amber-400 tabular-nums">{config.startingLevel}</span>
                </label>
                <input
                  type="range"
                  min={1}
                  max={10}
                  value={config.startingLevel}
                  onChange={(e) =>
                    setConfig((c) => ({ ...c, startingLevel: Number(e.target.value) }))
                  }
                  className="w-full accent-amber-500"
                />
              </div>
            </section>
          </div>
        )}

        {/* VIEW 4: Godot 4.7.2 Android Import & APK Guide */}
        {activeView === 'android_guide' && (
          <div className="grid grid-cols-1 lg:grid-cols-12 gap-6">
            <div className="lg:col-span-7 rounded-lg border border-slate-800 bg-[#111826] p-6 space-y-5">
              <div className="flex items-center gap-2 text-white">
                <FolderOpen className="h-5 w-5 text-amber-400" />
                <h2 className="text-lg font-bold">
                  خطوات استيراد وتشغيل اللعبة على Godot 4.7.2 للأندرويد
                </h2>
              </div>

              <ol className="space-y-4 text-sm leading-relaxed text-slate-300 list-decimal list-inside">
                <li>
                  اضغط على زر <strong className="text-amber-300">تحميل مشروع Godot (.ZIP)</strong> في أعلى الشاشة لحفظ حزمة المشروع على هاتفك.
                </li>
                <li>
                  استخدم تطبيق مدير الملفات لفك ضغط الملف داخل ذاكرة الهاتف، مثلاً في المسار:
                  <code dir="ltr" className="mx-1.5 rounded bg-[#0B0F17] px-2 py-0.5 font-mono text-xs text-amber-300">
                    /storage/emulated/0/Download/AshenValenceRPG/
                  </code>
                </li>
                <li>
                  افتح تطبيق <strong className="text-white">Godot v4.7.2</strong> على الأندرويد (كما في لقطة الشاشة المرفقة).
                </li>
                <li>
                  اضغط على <strong className="text-white">Importer un projet existant</strong> (أو زر <strong className="text-white">Scanner</strong> لاختيار المجلد تلقائياً)، ثم اختر ملف <code dir="ltr" className="font-mono text-xs text-amber-300">project.godot</code>.
                </li>
                <li>
                  سيعمل المشروع فوراً بمحرك <strong>Mobile Vulkan</strong> مع تحكم لمس متعدد الأصابع (عصا حركة يساراً، كاميرا لمس يميناً، وأزرار القتال والمهارات والحقيبة).
                </li>
                <li>
                  لتخصيص نموذج 3D خارجي لاحقاً (مثل Blender أو ReadyPlayerMe)، ضع ملف <code dir="ltr" className="font-mono text-xs text-amber-300">heroine.glb</code> داخل مجلد <code dir="ltr" className="font-mono text-xs text-amber-300">assets/models/</code> وسيتم استبدال النموذج الإجرائي تلقائياً.
                </li>
              </ol>
            </div>

            <div className="lg:col-span-5 rounded-lg border border-slate-800 bg-[#111826] p-4 flex flex-col gap-3">
              <div className="text-xs font-medium text-slate-300">
                بيئة الاستيراد المستهدفة (Godot v4.7.2.stable.official على أندرويد)
              </div>
              <div className="overflow-hidden rounded-md border border-slate-800 bg-[#0B0F17]">
                <img
                  src="/assets/aistudio/Screenshot_20261203-133829_b18644e5.jpg"
                  alt="Godot 4.7.2 Android Project Manager"
                  referrerPolicy="no-referrer"
                  className="w-full h-auto object-cover"
                />
              </div>
              <p className="text-xs text-slate-400 leading-relaxed">
                تم ضبط <code dir="ltr" className="font-mono text-slate-300">project.godot</code> ليتوافق مع الإصدار <span className="font-mono text-amber-300">4.7</span> ووضع <span className="font-mono text-amber-300">Mobile</span> ومعايير ضغط خامات <span className="font-mono text-slate-300">ETC2/ASTC</span> الخاصة بهواتف الأندرويد.
              </p>
            </div>
          </div>
        )}
      </main>
    </div>
  );
}
