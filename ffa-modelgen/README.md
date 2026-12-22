# Intern modellgenerator

Denna Maven-plugin innehåller endast den SDL-/Java-generering som behövs av
PoC:ens bygge. `SchemaModel`, SDL-frontend, Java-realisering, filägandekontroll
och ST4-mallar utgår från `../rimfrost-modellverktyg` och har anpassats till
PoC:ens befintliga annoteringar och livscykelbas. CLI, exempelruntime,
transportkod och övrigt projektmaterial har inte importerats.

`@handle` genererar dessutom en tunn, typad fasad mot PoC:ens `Rotlager<T>`.
Fasaderna innehåller ingen implementation av livscykel, transport eller signering.

Se [modellens bygg- och förvaltningsinstruktioner](../model/README.md).
