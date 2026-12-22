package se.fk.hundbidrag;

import se.fk.data.modell.v2.*;
import se.fk.hundbidrag.modell.YrkandeOmHundbidrag;
import se.fk.mimer.handles.Yrkanden;

import java.time.ZonedDateTime;
import java.util.UUID;

/** Förmånsexempel med genererad modell och PoC:ens befintliga datahantering. */
public final class Applikation {
    private static final ZonedDateTime DATUM = ZonedDateTime.parse("2026-01-01T00:00:00Z");
    private final Yrkanden<YrkandeOmHundbidrag> yrkanden;

    public Applikation(Yrkanden<YrkandeOmHundbidrag> yrkanden) {
        this.yrkanden = yrkanden;
    }

    public YrkandeOmHundbidrag handlagg() {
        return handlagg(UUID.randomUUID().toString());
    }

    public YrkandeOmHundbidrag handlagg(String processId) {
        var yrkande = new YrkandeOmHundbidrag("Hundutställning", "Collie");
        yrkande.setYrkandeDatum(DATUM);
        yrkande.setFrom(DATUM);
        var status = new Yrkandestatus();
        status.setStatus(YrkandeStatusEnum.YRKAT);
        yrkande.setYrkandeStatus(status);
        yrkande.getRollerIYrkandet().add(sokande(yrkande));
        var ersattning = beraknaErsattning(yrkande, 1000);
        yrkande.getAvserSakfragaStallningstagande().add(ersattning);
        yrkande.getAvserBeslut().add(fattaBeslut(ersattning));

        yrkanden.lagra(processId, yrkande);
        return fortsattHandlaggning(processId);
    }

    /** En senare processaktivitet ändrar modellobjekt, utan att hantera hash eller version. */
    public YrkandeOmHundbidrag fortsattHandlaggning(String processId) {
        var yrkande = yrkanden.lasProcess(processId);
        var ersattning = (Ersattning) yrkande.getAvserSakfragaStallningstagande().getFirst();
        ersattning.setErsattningsBelopp(1200);
        yrkande.beskrivning = "Hundutställning inklusive bad";
        return yrkanden.lagra(processId, yrkande);
    }

    private RollIYrkande sokande(YrkandeOmHundbidrag yrkande) {
        var fysiskPerson = new FysiskPerson();
        fysiskPerson.setId("19121212-1212");
        fysiskPerson.setFornamn("Demo");
        fysiskPerson.setEfternamn("Person");
        fysiskPerson.setKon("okänt");
        var person = new Persontyp();
        person.setFysiskPerson(fysiskPerson);
        var rolltyp = new Yrkanderoll();
        rolltyp.setYrkanderollTyp(YrkanderollTyper.BAS_SOKANDE);
        var roll = new RollIYrkande();
        roll.setId(UUID.randomUUID().toString());
        roll.setAvserYrkande(yrkande.getId());
        roll.setYrkanderoll(rolltyp);
        roll.setAvserPersontyp(person);
        return roll;
    }

    private Ersattning beraknaErsattning(YrkandeOmHundbidrag yrkande, double belopp) {
        var ersattning = new Ersattning();
        ersattning.setFaststallsForYrkande(yrkande.getId());
        ersattning.setFrom(DATUM);
        ersattning.setTom(DATUM.plusDays(1));
        ersattning.setErsattningsBelopp(belopp);
        ersattning.setBeloppsTyp(Beloppstyper.GRUNDBELOPP);
        ersattning.setOmfattningProcent(100);
        var period = new Periodisering();
        period.setPeriodisering(PeriodiseringReferensdata.DAG);
        ersattning.setPeriodisering(period);
        // Hundbidrag är en fiktiv lokal förmån. Vi tilldelar inte en officiell
        // Sakfragetyper-kod för en annan förmån och ändrar inte referensmodellen.
        return ersattning;
    }

    private Beslut fattaBeslut(Ersattning ersattning) {
        var typ = new Beslutstyp();
        typ.setId(UUID.randomUUID().toString());
        typ.setVersionsbesluttyp(Versionsbeslutstyper.SLUTGILTIGT);
        var utfall = new Beslutsutfallstyp();
        utfall.setBeslutsutfall(Beslutsutfall.BEVILJAT);
        var rad = new Beslutsrad();
        rad.getAvserSakfragaStallningstaganden().add(ersattning.getId());
        rad.setBeslutstyp(typ);
        rad.setBeslutsutfallstyp(utfall);
        var beslut = new Beslut();
        beslut.setBeslutsDatum(DATUM);
        beslut.getBeslutsrader().add(rad);
        return beslut;
    }
}
