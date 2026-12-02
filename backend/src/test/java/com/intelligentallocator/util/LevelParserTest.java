package com.intelligentallocator.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class LevelParserTest {
    @Test
    void understandsWordsNumbersScoresPercentagesAndGrades() {
        assertEquals(4, LevelParser.parse("advanced").level());
        assertEquals(5, LevelParser.parse("Expert").level());
        assertEquals(2, LevelParser.parse("beginner").level());
        assertEquals(4, LevelParser.parse("4").level());
        assertEquals(4, LevelParser.parse("8/10").level());
        assertEquals(4, LevelParser.parse("80%").level());
        assertEquals(4, LevelParser.parse("B2").level());
        assertEquals(3, LevelParser.parse("3 years").level());
        assertEquals(3.0, LevelParser.parse("3 years").years().doubleValue(), 1e-9);
    }

    @Test
    void explicitWordsBeatYears() {
        assertEquals(4, LevelParser.parse("advanced, 1 year").level());
    }

    @Test
    void rejectsWhatItCannotUnderstandInsteadOfGuessing() {
        assertThrows(IllegalArgumentException.class, () -> LevelParser.parse(""));
        assertThrows(IllegalArgumentException.class, () -> LevelParser.parse("0"));
        assertThrows(IllegalArgumentException.class, () -> LevelParser.parse("1000"));
        assertThrows(IllegalArgumentException.class, () -> LevelParser.parse("???"));
    }

    @Test
    void theForgivingVariantAssumesIntermediateAndSaysSo() {
        LevelParser.ParsedLevel p = LevelParser.interpret("???");
        assertEquals(3, p.level());
        assertTrue(p.assumed());
        assertFalse(LevelParser.interpret("expert").assumed());
    }
}
