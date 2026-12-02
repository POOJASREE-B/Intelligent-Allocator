package com.intelligentallocator.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.intelligentallocator.domain.DocumentKind;
import org.junit.jupiter.api.Test;

/** The accepted kinds and, as important, what is refused. The real-corpus numbers are in docs/EVALUATION.md. */
class DocumentClassifierTest {
    private static final String RESUME = "Jane Doe\njane@example.com\n+91 98765 43210\n\nSummary\nEngineer.\n\nExperience\nEngineer, Acme, 2020 - Present\nBuilt services.\n\nEducation\nB.Tech, 2016 - 2020\n\nSkills\nJava, Python\n";

    @Test
    void aResumeIsRecognisedFromItsSections() {
        var r = DocumentClassifier.classify(RESUME);
        assertThat(r.kind()).isEqualTo(DocumentKind.RESUME);
        assertThat(r.evidence()).contains("experience").contains("education").contains("skills");
    }

    @Test
    void aCertificateIsRecognisedFromItsWording() {
        var r = DocumentClassifier.classify("Certificate of Completion\nThis is to certify that A B has successfully completed the course X.\nCredential ID 12345. Issued by Y.");
        assertThat(r.kind()).isEqualTo(DocumentKind.CERTIFICATE);
    }

    @Test
    void aResearchPaperIsRecognisedFromItsStructure() {
        var r = DocumentClassifier.classify("Title\n\nAbstract\nWe study X.\n\nKeywords: a, b\n\n1. Introduction\nText [1].\n\n2. Methodology\nText.\n\n3. Results\nText.\n\n4. Conclusion\nText.\n\nReferences\n[1] A. Author. doi:10.1/x\n");
        assertThat(r.kind()).isEqualTo(DocumentKind.RESEARCH_PAPER);
    }

    @Test
    void everydayTextIsRefusedWithTheCountsThatDecidedIt() {
        for (String text : new String[] {
            "INVOICE 4471. Traffic signs 40 x 12.00. Total due 672.60. Payment within 30 days.",
            "The city council voted to approve new traffic signs near three schools after months of debate.",
            "Chocolate cake. Ingredients: flour, sugar, eggs. Bake at 180C for 35 minutes.",
            "Project report: Library system built with Java, Spring Boot and MySQL. Technology stack: Java, MySQL, Docker.",
            "A job posting. Responsibilities: write code. Requirements: Java, Python. Benefits: free lunch. Apply now."}) {
            var r = DocumentClassifier.classify(text);
            assertThat(r.kind()).as(text).isNull();
            assertThat(r.evidence()).contains("does not look like a resume, a certificate or a research paper");
        }
    }

    @Test
    void aWordLikeCertifiedInsideACvDoesNotTurnItIntoACertificate() {
        assertThat(DocumentClassifier.classify(RESUME + "\nCertifications\nAWS certified developer, has successfully completed training.\n").kind()).isEqualTo(DocumentKind.RESUME);
    }

    @Test
    void emptyAndBlankTextAreNotDocuments() {
        assertThat(DocumentClassifier.classify(null).kind()).isNull();
        assertThat(DocumentClassifier.classify(" \n\t ").kind()).isNull();
    }
}
