package com.orbit.menu;

/** Target method used to verify the in-app Pine ART hook engine. */
public final class HookDemo {
    private HookDemo() { }

    public static int target(int x) {
        return x + 1;
    }
}
