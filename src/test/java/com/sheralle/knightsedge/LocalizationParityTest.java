package com.sheralle.knightsedge;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import org.junit.Test;

import java.io.IOException;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class LocalizationParityTest {
    private static final Path LANG_DIR = Path.of("src", "main", "resources", "assets", "knights_edge", "lang");
    private static final List<String> REQUIRED_LOCALES = List.of(
            "en_us", "zh_cn", "zh_tw", "lzh",
            "ja_jp", "ko_kr",
            "de_de", "fr_fr", "it_it", "es_es"
    );
    private static final Pattern FORMAT_SPEC = Pattern.compile("%%|%(?:\\d+\\$)?[sdfox]");
    private static final Type MAP_TYPE = new TypeToken<Map<String, String>>() {}.getType();

    @Test
    public void allTenLocalesMatchKeySetFormatSpecifiersAndEncoding() throws IOException {
        Gson gson = new Gson();
        Path enPath = LANG_DIR.resolve("en_us.json");
        assertTrue("Missing en_us.json", Files.exists(enPath));
        Map<String, String> base = gson.fromJson(Files.readString(enPath, StandardCharsets.UTF_8), MAP_TYPE);
        assertTrue("Expected full KnightsEdge lang key set", base.size() >= 540);

        for (String locale : REQUIRED_LOCALES) {
            Path path = LANG_DIR.resolve(locale + ".json");
            assertTrue("Missing locale file: " + locale + ".json", Files.exists(path));
            byte[] bytes = Files.readAllBytes(path);
            assertFalse(locale + ".json must not have UTF-8 BOM",
                    bytes.length >= 3 && (bytes[0] & 0xFF) == 0xEF && (bytes[1] & 0xFF) == 0xBB && (bytes[2] & 0xFF) == 0xBF);
            String text = new String(bytes, StandardCharsets.UTF_8);
            assertFalse(locale + ".json must use LF line endings", text.contains("\r\n"));

            Map<String, String> current = gson.fromJson(text, MAP_TYPE);
            assertEquals("Key set mismatch in " + locale + ".json", base.keySet(), current.keySet());

            for (Map.Entry<String, String> entry : base.entrySet()) {
                String key = entry.getKey();
                String val = current.get(key);
                assertFalse("Blank value in " + locale + ".json for key " + key, val == null || val.isBlank());
                assertEquals("Format specifier mismatch in " + locale + ".json for key " + key,
                        extractSpecs(entry.getValue()), extractSpecs(val));
            }
        }
    }

    private static List<String> extractSpecs(String value) {
        List<String> specs = new ArrayList<>();
        Matcher m = FORMAT_SPEC.matcher(value);
        while (m.find()) {
            specs.add(m.group());
        }
        Collections.sort(specs);
        return specs;
    }
}
