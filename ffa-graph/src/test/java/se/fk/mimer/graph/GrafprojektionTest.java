package se.fk.mimer.graph;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.charset.StandardCharsets;

/**
 * Verifierar vilka objekt, relationer och egenskaper som lämnar dokumentet för grafen.
 */
class GrafprojektionTest {
    private static final String INPUT = """
            {"@type":"se.fk.data.modell.v2.Yrkande", "id":"y", "version":2,
             "from":"2026-01-01T00:00:00Z", "ras":"Collie",
             "rollerIYrkandet":[{"avserPersontyp":{"varde":{"fysiskPerson":{"id":{"varde":"19121212-1212"}}}}}],
             "avserBeslut":[{"@type":"se.fk.data.modell.v2.Beslut", "id":"b", "version":1}],
             "avserSakfragaStallningstagande":[{"@type":"se.fk.data.modell.v2.Ersattning", "id":"e", "version":2,
               "ersattningsBelopp":{"varde":1200.0, "valuta":"iso4217:SEK"}}]}
            """;

    @Test
    void valdaObjektBlirNoderMedRelationerOchPlattaEgenskaper() {
        String cypher = new Grafprojektion().projektera(INPUT.getBytes(StandardCharsets.UTF_8));
        assertEquals(3, cypher.lines().filter(line -> line.startsWith("MERGE (n") && !line.contains("->")).count());
        assertEquals(2, cypher.lines().filter(line -> line.startsWith("MERGE (n") && line.contains("->")).count());
        assertTrue(cypher.contains("SET n0:`Yrkande`"));
        assertTrue(cypher.contains("[:`AVSERSAKFRAGASTALLNINGSTAGANDE` {"));
        assertTrue(cypher.contains("[:`AVSERBESLUT` {"));
        assertTrue(cypher.contains("`ersattningsBelopp_varde`: 1200.0"));
        assertFalse(cypher.contains("19121212-1212"));
        assertFalse(cypher.contains("Collie"));
        assertEquals(cypher, new Grafprojektion().projektera(INPUT.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void okandaObjekttyperOchDubblaIdentiteterAvvisas() {
        assertThrows(IllegalArgumentException.class, () -> new Grafprojektion().projektera(
                INPUT.replace("se.fk.data.modell.v2.Ersattning", "okand.Modell").getBytes(StandardCharsets.UTF_8)));
        assertThrows(IllegalArgumentException.class, () -> new Grafprojektion().projektera(
                INPUT.replace("\"id\":\"e\"", "\"id\":\"y\"").getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void textMedCitatteckenOchRadbrytningEscapas() {
        var json = tools.jackson.databind.json.JsonMapper.builder().build();
        var root = json.createObjectNode();
        root.put("@type", "se.fk.data.modell.v2.Handlaggning");
        root.put("id", "h");
        root.put("version", 1);
        root.set("yrkande", json.readTree(INPUT));
        root.put("handlaggningsIdVarde", "En \"hund\"\nRad två");
        String cypher = new Grafprojektion().projektera(json.writeValueAsBytes(root));
        assertTrue(cypher.contains("\\\"hund\\\""));
        assertTrue(cypher.contains("\\nRad två"));
    }
}
