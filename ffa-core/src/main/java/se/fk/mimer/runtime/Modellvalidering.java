package se.fk.mimer.runtime;

import se.fk.data.modell.base.Livscykelhanterad;

/**
 * Gemensamma strukturkrav. Förmånsregler, exempelvis beloppets storlek, hör till förmånen.
 */
final class Modellvalidering {
    private Modellvalidering() {
    }

    static void kontrollera(Livscykelhanterad root) {
        if (root == null) throw new IllegalArgumentException("Rotobjekt saknas");
        se.fk.data.modell.internal.LifecycleCopies.index(root);
        if (root instanceof se.fk.data.modell.v2.Handlaggning handlaggning) {
            if (handlaggning.getYrkande() == null || handlaggning.getUppgifter() == null)
                throw new IllegalArgumentException("Handläggningens yrkande eller uppgiftssamling saknas");
            if (handlaggning.getUppgifter().stream().anyMatch(java.util.Objects::isNull))
                throw new IllegalArgumentException("Handläggningen innehåller en tom uppgift");
            if (handlaggning.getSkapadTS() != null && handlaggning.getAvslutadTS() != null
                    && handlaggning.getSkapadTS().isAfter(handlaggning.getAvslutadTS()))
                throw new IllegalArgumentException("Handläggningens tidsintervall är ogiltigt");
            kontrollera((Livscykelhanterad) handlaggning.getYrkande());
            return;
        }
        // Nya @handle-typer får den gemensamma identitetskontrollen ovan.
        // Ytterligare modellspecifika regler kan läggas till utan nya lagringsimplementationer.
        if (!(root instanceof se.fk.data.modell.v2.Yrkande yrkande)) return;
        if (yrkande.getRollerIYrkandet() == null || yrkande.getRollerIYrkandet().isEmpty())
            throw new IllegalArgumentException("Yrkandets roller saknas");
        if (yrkande.getAvserSakfragaStallningstagande() == null || yrkande.getAvserBeslut() == null)
            throw new IllegalArgumentException("Yrkandets samlingar saknas");
        for (var roll : yrkande.getRollerIYrkandet()) {
            if (roll == null || roll.getAvserPersontyp() == null)
                throw new IllegalArgumentException("Yrkanderollens person saknas");
        }
        for (var sakfraga : yrkande.getAvserSakfragaStallningstagande()) {
            if (sakfraga == null)
                throw new IllegalArgumentException("Sakfråga saknas");
            if (sakfraga instanceof se.fk.data.modell.v2.Ersattning e && !Double.isFinite(e.getErsattningsBelopp()))
                throw new IllegalArgumentException("Ersättning måste ha ett ändligt belopp");
            if (sakfraga.getFrom() != null && sakfraga.getTom() != null && sakfraga.getFrom().isAfter(sakfraga.getTom()))
                throw new IllegalArgumentException("Sakfrågans period är ogiltig");
        }
    }

}
