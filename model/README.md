# Modellgenerering i PoC:en

`rimfrost.graphqls` är en oförändrad modellsnapshot från
`../rimfrost-modellverktyg/schema/rimfrost.graphqls`. SDL-filens inledande
källreferens anger dess tidigare Java-proveniens. Endast modell och nödvändig
kodgenerering har hämtats; den andra implementationens runtimekontrakt,
lagringsfasader, transportexempel och livscykelimplementation används inte.

Från projektroten:

```sh
mvn clean test
# Endast generator och kärna, inklusive generering och kompilering:
mvn -pl ffa-core -am compile
```

Maven bygger först den interna pluginmodulen `ffa-modelgen`. Kärnans
`generate-sources` kör sedan SDL-parsern, den oberoende mellanmodellen och
ST4-mallarna. Resultatet blir 137 modelltyper, två handle-fasader och ett manifest i
`ffa-core/target/generated-sources/ffa/`. Generatorberoenden såsom GraphQL Java
och ST4 är byggverktyg och ingår inte i kärnans körberoenden. Inga filer i
grannprojektet behövs efter importen.

## Java-realisering

`java.json` binder SDL-typerna till `se.fk.data.modell.v2`, med enums,
komposition och arv från den nyare modellen. `ProduceratResultat` ingår inte
i den genererade modellen; `Yrkande.avserSakfragaStallningstagande` innehåller
bland annat `Ersattning` via `SakfragaStallningstagande`.

Profilen återanvänder PoC:ens handskrivna
`se.fk.data.modell.base.Livscykelhanterad`. Identitet, hashreferens, automatisk
versionsökning och ändringsflagga kommer från samma implementation som tidigare.
Generatorn skriver varken en ny livscykelbas eller lokala `id`-/`version`-fält
i dessa klasser. PoC:ens JSON, migrering och signering finns kvar i `ffa-core`.

SDL:s `UUID` realiseras som `String` i denna profil för att behålla PoC:ens
befintliga identitets- och lagringskontrakt. Nya livscykelidentiteter skapas
fortfarande automatiskt som UUID-strängar. `ZonedDateTime` behåller sin Java-typ.
Enumen `YrkandeStatus` får Java-namnet `YrkandeStatusEnum` för att inte kollidera
med klassen `Yrkandestatus` på filsystem som inte skiljer på stora och små bokstäver.

Annoteringsbindningarna finns också i profilen: PII på personuppgifter,
beloppsomslag på ersättningsbelopp och rollomslag på yrkanderollens person.
`@Context` använder uttryckliga PoC-URI:er under `/kontext/poc/rimfrost/`;
de är inte en deklaration om publicerade officiella kontextdokument.
Abstrakta hierarkiers `@JsonTypeInfo` och `@JsonSubTypes` härleds ur modellen.
Ingen separat typadapter behöver underhållas eller genereras.

Listor börjar som tomma, ändringsbara samlingar. POJO-objekt kan byggas upp
stegvis, liksom i den tidigare PoC:en. SDL:s constraints finns i manifestet;
detta innebär inte att fullständig SDL-validering har införts i Java.

## Handskriven kod och historik

Ändra SDL, profil eller generatorns mallar och bygg igen. Genererade filer ägs
av manifestet `.rimfrost-modelgen.json`; regenerering avbryts om en sådan fil
har ändrats för hand. Förmånsutvidgningen `YrkandeOmHundbidrag` ligger kvar i
handskriven kod. Både `ras` och `beskrivning` hör till det lokala exemplet.
Hundbidrag är fiktivt och ges ingen missvisande kod ur en annan officiell förmån.

Den genererade modellen är den enda verksamhetsmodellen i kärnan. Den gamla
handskrivna modellen och dess kompatibilitetsingångar har tagits bort.
Historiska JSON-format testas före Java-bindning, med genererade modellklasser
eller små testposter. Demots historiska representation använder formatsteget
2 → 3. Att bevara formatmigrering är inte en automatisk semantisk konvertering
av alla gamla PoC-dokument till den nya informationsmodellen.

## Handle-fasader

De befintliga SDL-markeringarna räcker för dessa två rötter:

```graphql
type Yrkande @handle { # ... }
type Handlaggning @handle { # ... }
```

Generatorn skapar `se.fk.mimer.handles.Yrkanden<T extends Yrkande>` och
`Handlaggningar<T extends Handlaggning>`. Java-namnen anges av `facadePackage`
och `facades` i profilen. En ny markerad modelltyp får annars namnet
`TypnamnHandle`. Dess Java-bindning måste använda PoC:ens livscykelbas.
När `@handle` tas bort försvinner även den tidigare genererade fasaden;
en eventuell namnbindning i profilen ska då tas bort.

Fasaderna delegerar `lagra`, `las`, `lasProcess` och `lasLeverans` till
`Rotlager<T>`. Endast den gemensamma implementationen `ForvaltadeObjekt<T>`
utför kopiering, hashjämförelse, versionering, JSON, migrering och signering.
Modellrötter får `@Handle`, som ärvs av lokala förfiningar. Infrastrukturen
avvisar modelltyper som saknar markeringen. Förmånskoden kan inte använda en
`Handlaggning` eller en `Ersattning` som typargument till `Yrkanden`.

Uppstartskoden kopplar samman typad fasad och runtime, exempelvis:

```java
var yrkanden = new Yrkanden<>(new ForvaltadeObjekt<>(
    YrkandeOmHundbidrag.class, lager, privatNyckel, publikNyckel));

var handlaggningar = new Handlaggningar<>(new ForvaltadeObjekt<>(
    Handlaggning.class, lager, privatNyckel, publikNyckel,
    YrkandeOmHundbidrag.class));
```

Förmånen får en färdig fasad och använder modellobjekt. Nycklar och
lagringsadaptrar finns bara i infrastrukturen. Typen som skickas till
`ForvaltadeObjekt` registreras automatiskt. Extra klassargument registrerar
lokala undertyper som kan förekomma inbäddade, här det lokala yrkandet i
handläggningens deklarerade `Yrkande`-fält. Registreringen använder
`builder.registerSubtypes(new NamedType(typ, typ.getName()))` i dokument-,
kopierings- och hash-mappers. En oregistrerad undertyp avvisas vid bindning.

`Handlaggning.yrkande` är märkt `@owns`. PoC:ens Java/JSON-realisering skickar
hela den inbäddade objektgrafen som ett dokument. En inbäddad handle skickas
inte samtidigt som en separat rot. Ett separat lagrat yrkandesnapshot ändras
alltså inte när ett nytt handläggningssnapshot skickas. Versionskontroll och
transaktion gäller den skickade roten; ingen atomisk transaktion mellan
fristående handles har införts.

`lasProcess` använder fortfarande cachens senaste leverans för ett
korrelations-id. Därför använder demon separata rotströmmar: `processId` för
yrkandet och `processId + "/handlaggning"` för handläggningen. Fasaderna ändrar
inte transportens eller cachens nyckelkontrakt.

Konsumenter använder de genererade fasaderna, som delegerar till samma
runtime. Det behövs inga
GraphQL Query-/Mutation-operationer eller en GraphQL-server för denna generering.
