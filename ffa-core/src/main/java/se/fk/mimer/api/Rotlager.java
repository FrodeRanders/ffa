package se.fk.mimer.api;

import se.fk.data.modell.base.Livscykelhanterad;

/**
 * Gemensamt objektkontrakt bakom genererade handle-fasader.
 * En lagring omfattar roten och dess inbäddade tillstånd i ett dokument.
 */
public interface Rotlager<T extends Livscykelhanterad> {
    T las(String id);

    /** Returnerar en fristående arbetskopia med lagrade versioner; originalet ändras inte. */
    T lagra(T root);

    T lagra(String korrelationsId, T root);

    T lasProcess(String korrelationsId);

    T lasLeverans(String dataleveransId);
}
