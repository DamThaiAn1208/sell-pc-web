package iuh.fit.webpc.controller;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

final class BrandFilterLogos {
    private static final Pattern NON_ALPHANUMERIC = Pattern.compile("[^a-z0-9]");
    private static final Map<String, String> FILES = Map.ofEntries(
            Map.entry("acer", "acer.svg"),
            Map.entry("adata", "adata.png"),
            Map.entry("aigo", "aigo.png"),
            Map.entry("amd", "amd.svg"),
            Map.entry("aoc", "aoc.svg"),
            Map.entry("asus", "asus.svg"),
            Map.entry("aula", "aula.png"),
            Map.entry("colorful", "colorful.png"),
            Map.entry("coolermaster", "coolermaster.svg"),
            Map.entry("corsair", "corsair.svg"),
            Map.entry("deepcool", "deepcool.svg"),
            Map.entry("dell", "dell.svg"),
            Map.entry("gigabyte", "gigabyte.svg"),
            Map.entry("gskill", "gskill.png"),
            Map.entry("hp", "hp.svg"),
            Map.entry("intel", "intel.svg"),
            Map.entry("jbl", "jbl.svg"),
            Map.entry("keychron", "keychron.svg"),
            Map.entry("kingston", "kingston.svg"),
            Map.entry("lenovo", "lenovo.svg"),
            Map.entry("lg", "lg.svg"),
            Map.entry("logitech", "logitech.svg"),
            Map.entry("msi", "msi.svg"),
            Map.entry("nzxt", "nzxt.svg"),
            Map.entry("razer", "razer.svg"),
            Map.entry("samsung", "samsung.svg"),
            Map.entry("seagate", "seagate.svg"),
            Map.entry("sony", "sony.svg"),
            Map.entry("teamgroup", "teamgroup.svg"),
            Map.entry("thermaltake", "thermaltake.png"));

    private BrandFilterLogos() {
    }

    static Map<String, String> urlsFor(List<String> brands) {
        Map<String, String> logos = new HashMap<>();
        for (String brand : brands) {
            String slug = NON_ALPHANUMERIC.matcher(brand.toLowerCase(Locale.ROOT)).replaceAll("");
            String filename = FILES.get(slug);
            if (filename != null) {
                logos.put(brand, "/images/brands/" + filename);
            }
        }
        return Map.copyOf(logos);
    }
}
