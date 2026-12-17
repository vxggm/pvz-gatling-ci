package com.openpvz.perf;

public final class CompatibilityActivity extends PerfActivity {
    @Override
    protected String nativeLibrary() {
        // 与 PerfActivity 共用同一个 so 名（避免复制改名导致的 SONAME 不匹配崩溃），
        // vk10/vk13 的区别只在 shader 目录（shaders-vk10 / shaders）。
        return "pvz_perf";
    }
}
