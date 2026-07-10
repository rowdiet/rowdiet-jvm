package dev.rowdiet.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class JsonTest {
    @Test
    void parsesNestedStructures() {
        Object value = Json.parse("{\"a\": [1, 2.5, true, null, \"x\"], \"b\": {\"c\": \"d\"}}");
        Map<?, ?> object = (Map<?, ?>) value;
        List<?> array = (List<?>) object.get("a");
        assertEquals(1L, array.get(0));
        assertEquals(2.5, array.get(1));
        assertEquals(Boolean.TRUE, array.get(2));
        assertNull(array.get(3));
        assertEquals("x", array.get(4));
        assertEquals("d", ((Map<?, ?>) object.get("b")).get("c"));
    }

    @Test
    void decodesEscapes() {
        assertEquals("a\nb\t\"q\"\\A", Json.parse("\"a\\nb\\t\\\"q\\\"\\\\\\u0041\""));
        assertEquals("😀", Json.parse("\"\\ud83d\\ude00\""));
        assertEquals("—", Json.parse("\"\\u2014\""));
    }

    @Test
    void parsesNumbers() {
        assertEquals(42L, Json.parse("42"));
        assertEquals(-7L, Json.parse("-7"));
        assertEquals(1000.0, Json.parse("1e3"));
        assertEquals(0.25, Json.parse("0.25"));
        assertEquals(1.8446744073709552E19, Json.parse("18446744073709551615"));
    }

    @Test
    void rejectsMalformedInput() {
        assertThrows(Json.ParseException.class, () -> Json.parse("1 x"));
        assertThrows(Json.ParseException.class, () -> Json.parse("{\"a\":}"));
        assertThrows(Json.ParseException.class, () -> Json.parse("\"unterminated"));
        assertThrows(Json.ParseException.class, () -> Json.parse("{\"a\":1,}"));
        assertThrows(Json.ParseException.class, () -> Json.parse("\"bad\\qescape\""));
        assertThrows(Json.ParseException.class, () -> Json.parse("\"ctrl\nchar\""));
        assertThrows(Json.ParseException.class, () -> Json.parse(""));
    }

    @Test
    void writesEscapedStrings() {
        StringBuilder sb = new StringBuilder();
        InputJson.appendString(sb, "a\"b\\c\nd\u0001");
        assertEquals("\"a\\\"b\\\\c\\nd\\u0001\"", sb.toString());
    }
}
