package com.intelligentallocator.service;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class CsvAndLikeTest {
    @Test
    void spreadsheetFormulasAreDefused() {
        assertEquals("'=SUM(A1:A9)", PlanService.cell("=SUM(A1:A9)"));
        assertEquals("'+1", PlanService.cell("+1"));
        assertEquals("'-2", PlanService.cell("-2"));
        assertEquals("'@cmd", PlanService.cell("@cmd"));
        assertEquals("Write report", PlanService.cell("Write report"));
        assertEquals("", PlanService.cell(null));
        assertEquals("2026-11-16", PlanService.cell(java.time.LocalDate.of(2026, 11, 16)));
    }

    @Test
    void typedWildcardsAreLiteralInSearches() {
        assertEquals("100!%", DirectoryService.escapeLike("100%"));
        assertEquals("a!_b", DirectoryService.escapeLike("a_b"));
        assertEquals("wow!!", DirectoryService.escapeLike("wow!"));
        assertEquals("!%!%!%", DirectoryService.escapeLike("%%%"));
        assertEquals("plain text", DirectoryService.escapeLike("plain text"));
    }
}
