# Darstellung individuell gefärbter Monats- und Ganztagsbalken vereinheitlichen

## Ziel-Repository und Freigabegrenzen

Vorgesehenes Ziel: `Pr3st0n007/TimeLeaf` (`https://github.com/Pr3st0n007/TimeLeaf`).
Repository und Sichtbarkeit sind vor einer Veröffentlichung gemeinsam mit diesem
vollständigen Entwurf erneut zu bestätigen. Die Freigabe zur Veröffentlichung
autorisiert weder Implementierung noch Issue-Schließung.

Es sind keine Issue-Kommentare geplant. Das vollständige verfügbare
Interviewprotokoll steht unten.

## Datenschutzprüfung

Die Originalnotiz, die Screenshots, die Formularantworten und die Codebefunde
enthalten keine Namen, Zugangsdaten, Tokens oder anderen personenbezogenen
Daten. Die Screenshots zeigen ausschließlich TimeLeaf-Kalenderelemente und
Inventartermine. Sie werden nicht als Issue-Anhänge vorgesehen. Es wurden keine
Inhalte redigiert. Einschränkung: Ohne explizite Bestätigung des
Repository-Status können weder dessen Sichtbarkeit noch die spätere öffentliche
Erreichbarkeit der Inhalte als bestätigt gelten.

## Originalnotiz

```text
Custom color label darstellung verändern in monatsansicht. Cusotm label ist links eckig und auf der rechten seite rund. - Cusotm color label für
     ganztagestermin in wochenansicht ist auch häßlich
```

## Problem und Ziel

Horizontal dargestellte Termine mit einer individuellen Terminfarbe sehen in
Monatsansicht und Ganztagszeile uneinheitlich aus. Die Darstellung setzt die
Kalenderfarbe derzeit mehrfach und asymmetrisch ein: Je nach Client gibt es einen
gleichmäßigen Rand plus einen weiteren linken Kalenderfarbmarker oder einen
verdickten linken Rand. Bei mehrtägigen Terminen wird zudem nur eine Seite
abgerundet, sodass ein links eckiges und rechts rundes Segment entsteht.

Ziel ist eine ruhige, konsistente Balkengeometrie auf Android und im Web:

- Die individuelle Terminfarbe füllt den Terminbalken.
- Die Kalenderfarbe kennzeichnet den Kalender ausschließlich durch einen
  gleichmäßigen äußeren Rand.
- Sichtbare Segmente sind beidseitig abgerundet.
- Fortsetzungen über eine Wochen- oder Ansichtsgrenze bleiben durch `‹`/`›`
  erkennbar, ohne an der Fortsetzungsseite eckig zu werden.

## Betroffene Szenarien

### Monatsansicht

1. Einen Termin mit individueller Terminfarbe in der Monatsansicht anzeigen.
2. Den Balken als eintägigen Termin, ganztägigen Termin und mehrtägigen Termin
   betrachten.
3. Besonders den Beginn und das Ende eines über eine Wochen- oder Ansichtsgrenze
   fortgesetzten Termins betrachten.

**Ist-Verhalten:** Der lokale Code zeichnet bei individuell gefärbten Terminen
einen farbigen Balken, einen äußeren Kalenderfarbrand und zusätzlich eine
3-dp-Markierung bzw. einen verdickten Rand an der linken Seite. Fortsetzungen
werden an der nicht sichtbaren Balkenseite eckig abgeschlossen.

**Soll-Verhalten:** Der zusätzliche innere bzw. verdickte linke Marker entfällt.
Die Kalenderfarbe erscheint gleichmäßig als äußerer Rand. Beide sichtbaren
Segmentenden sind abgerundet; `‹` und `›` kennzeichnen Fortsetzungen.

### Ganztagszeile der Wochenansicht

1. Einen ganztägigen oder mehrtägigen Termin mit individueller Terminfarbe
   anlegen.
2. Die Ganztagszeile in der Android- und Web-Wochenansicht öffnen.
3. Form, Rand, Marker und Fortsetzungszeichen vergleichen.

**Ist-Verhalten:** Android verwendet dieselbe Balkenkomponente wie die
Monatsansicht und übernimmt damit deren doppelte Kalenderfarbkennzeichnung. Im
Web besitzt die Ganztagszeile nicht dieselbe angepasste Regel wie die
Monatsansicht.

**Soll-Verhalten:** Die Ganztagszeile verwendet denselben Aufbau wie die
Monatsansicht: individuelle Füllung, gleichmäßiger Kalenderfarbrand, abgerundete
Enden und vorhandene Fortsetzungszeichen.

## Bestätigtes Konzept

- Die individuelle Terminfarbe und die Kalenderfarbe bleiben getrennte
  Merkmale. Die individuelle Terminfarbe färbt die Fläche; die Kalenderfarbe
  kennzeichnet die Kalenderzugehörigkeit. [Q1/A1, Q6/A6]
- Der zusätzliche linke 3-dp-Marker bzw. verdickte linke Rand entfällt; die
  Kalenderfarbe wird nur gleichmäßig außen verwendet. [Q1/A1, Q6/A6]
- Balkensegmente werden an beiden sichtbaren Enden abgerundet. `‹`/`›` bleiben
  die Fortsetzungsinformation für Ansichtsgrenzen. [Q2/A2, Q8/A8]
- Enthalten sind Android-Monat, Android-Wochen-Ganztagszeile, Web-Monat und
  Web-Wochen-Ganztagszeile. [Q3/A3, Q4/A4, Q6/A6, Q7/A7]
- Uhrzeitgebundene Blöcke im Android- oder Web-Stundenraster, Suche, Details und
  Widgets bleiben unverändert. [Q3/A3, Q9/A9]
- Termine ohne individuelle Terminfarbe sowie Alpha-/Transparenzwerte bleiben
  unverändert. [Q5/A5]
- Farbauswahl, Datenmodell, Synchronisierung, Kalenderzugehörigkeit und
  Berechtigungen bleiben unverändert.

## Umfang und Ausschlüsse

**Eingeschlossen:**

- Android: individuelle Farbdarstellung horizontaler Terminbalken in der
  Monatsansicht.
- Android: individuelle Farbdarstellung horizontaler Termine in der
  Ganztagszeile der Wochenansicht.
- Web: individuelle Farbdarstellung horizontaler Terminbalken in der
  Monatsansicht.
- Web: individuelle Farbdarstellung horizontaler Termine in der Ganztagszeile
  der Wochenansicht.
- Eintägige, ganztägige, mehrtägige und an Wochen-/Ansichtsgrenzen
  fortgesetzte Termine.
- Sichtbare Ecken, Kalenderfarbrand, entfallende linke Zusatzmarkierung sowie
  bestehende Fortsetzungszeichen.

**Ausgeschlossen:**

- Uhrzeitgebundene Terminblöcke im Stundenraster von Web und Android.
- Suche, Termindetails und Android-Widgets.
- Änderungen am Farbpicking oder an verfügbaren Farben.
- Änderungen an gespeicherten Farben, Kalenderfarben, APIs, Datenbank,
  Synchronisierung, Berechtigungen oder Kalenderzugehörigkeit.
- Eine neue Alternativansicht für mehrtägige Termine.

## Relevante lokale Codebefunde

Stand: lokaler Arbeitsstand auf Branch `create-first-release`. Der lokale
Arbeitsbaum enthält bereits andere uncommittete Änderungen; dieser Entwurf
gehört weder zu ihnen noch wurde der Arbeitsbaum zur Umsetzung verändert.

- [`CalendarSpanBars.kt`](../../android/app/src/main/kotlin/com/timeleaf/ui/calendar/CalendarSpanBars.kt):
  Gemeinsamer Android-Renderer für Monats- und Wochen-Ganztagsbalken. Mit
  individueller Terminfarbe werden ein äußerer `border` in Kalenderfarbe und ein
  zusätzlicher 3-dp-`span-calendar-marker` innen links gezeichnet. Die Ecken
  werden abhängig von `continuesBefore`/`continuesAfter` asymmetrisch geformt.
- [`CalendarScreen.kt`](../../android/app/src/main/kotlin/com/timeleaf/ui/calendar/CalendarScreen.kt):
  Eintägige Monats-Einträge verwenden `MonthEventBar`. Auch dort gibt es bei
  individueller Farbe den äußeren Kalenderfarbrand plus den linken 3-dp-Marker.
- [`WeekView.kt`](../../android/app/src/main/kotlin/com/timeleaf/ui/calendar/WeekView.kt):
  `AllDayStrip` ruft `CalendarSpanBars` auf und erhält dadurch dieselbe
  doppelte Kalenderkennzeichnung wie die Monats-Spannbalken.
- [`CalendarClient.tsx`](../../apps/web/src/components/CalendarClient.tsx):
  Web-Termine erhalten bei individueller Terminfarbe die individuelle Fläche
  und die Kalenderfarbe als `borderColor`; mehrtägige bzw. Ganztagsereignisse
  werden als horizontale Events ausgegeben.
- [`globals.css`](../../apps/web/src/app/globals.css):
  Die Monatsregel erhöht bei `.has-event-label-color` die linke Border-Breite
  auf 3 px zusätzlich zum regulären Rand. `.calendar-span` setzt je nach
  Fortsetzung eine Seite auf eckig. Die Ganztagszeile der Wochenansicht erhält
  diese Monatsregeln nicht.
- [`event-calendar-color-identification-draft.md`](./event-calendar-color-identification-draft.md):
  Ein vorhandener, lokaler, nicht als veröffentlicht bestätigter Entwurf hält
  die übergreifende Farbsemantik fest. Dieser neue Entwurf behandelt als
  abgegrenzte Korrektur ausschließlich die Balkengeometrie und Kennzeichnung.
  Die Entwürfe dürfen vor Veröffentlichung nicht ungeprüft als unabhängig oder
  identisch behandelt werden.

## Glossar-Snapshot

Lokale Quelle: [`GLOSSARY.md`](../../GLOSSARY.md). Es wurden in diesem Interview
keine neuen Glossareinträge hinzugefügt; die vorhandenen Begriffe sind für dieses
Problem ausreichend.

> **Calendar Color (Kalenderfarbe)**: A color associated with a calendar that
> visually identifies that calendar and its events. An event's individual label
> color does not change this association.
>
> **Event Label Color (Individuelle Terminfarbe)**: An optional color assigned to
> an individual event for visual distinction. It does not change which calendar
> the event belongs to.

## Alternativen und Abwägungen

### Doppelte linke Kennzeichnung beibehalten

Der äußere Kalenderfarbrand und der zusätzliche linke Marker machen die
Kalenderzugehörigkeit besonders stark sichtbar. Bei kleinen Chips reduziert die
doppelte Kennzeichnung jedoch Textplatz und erzeugt eine visuell schwerere
linke Seite, obwohl die Kalenderfarbe bereits im Rand vorhanden ist. Deshalb
verworfen. [Q1/A1, Q6/A6]

### Flache Fortsetzungskante beibehalten

Eine flache Kante kann formal anzeigen, dass ein Termin über die Zell- oder
Wochengrenze weiterläuft. Sie erzeugt aber genau das bemängelte links
eckig/rechts rund-Muster. Die vorhandenen `‹`/`›`-Zeichen reichen als
Fortsetzungsinformation aus; deshalb werden beide Seiten abgerundet. [Q2/A2,
Q8/A8]

### Geltungsbereich auf alle Terminblöcke erweitern

Zeitgebundene Wochen-/Tagesblöcke könnten ebenfalls umgestaltet werden. Das
würde jedoch die vertikale Geometrie, Überlappungsdarstellung und
Stundenraster-Logik in den Issue einbeziehen. Für diese Notiz bleiben sie
ausgeschlossen. [Q3/A3, Q9/A9]

## Annahmen und offene Fragen

- Die 1-px-Außenrandbreite orientiert sich am bestehenden Web-Rand; im Android-
  Material-Layout entspricht dies dem derzeit verwendeten 1 dp.
- Die vorhandenen Fortsetzungszeichen `‹`/`›` bleiben unverändert. Eine neue
  Grafik oder ein zusätzliches „Fortsetzung“-Label ist nicht vorgesehen.
- Die exakte Rundung darf vorhandene Designwerte wiederverwenden; die
  Akzeptanzvorgabe ist visuelle Symmetrie, nicht eine neue allgemeine
  Radiuskonstante.
- Es bestehen nach bestätigtem gemeinsamen Verständnis keine offenen fachlichen
  Fragen.

## ADR

Kein ADR vorgeschlagen. Die Entscheidung ist leicht umkehrbar, ist keine
schwerwiegende Architekturentscheidung und löst ausschließlich eine visuelle
Formfrage ohne neue Systemgrenzen.

## Verifizierbare Abnahmekriterien

- [ ] Individuell gefärbte Android-Monatstermine zeigen die individuelle Farbe
  als Fläche und einen gleichmäßigen Rand in Kalenderfarbe.
- [ ] Der zusätzliche innere 3-dp-Linkmarker ist in diesen Android-Monatsterminen
  nicht mehr vorhanden.
- [ ] Individuell gefärbte Android-Ganztagstermine in der Wochenansicht verwenden
  dieselbe Flächen- und Randdarstellung wie die Monatsansicht.
- [ ] Individuell gefärbte Web-Monatstermine zeigen einen gleichmäßigen
  Kalenderfarbrand ohne verdickte linke Seite.
- [ ] Individuell gefärbte Web-Ganztagstermine in der Wochenansicht verwenden
  dieselbe Flächen- und Randdarstellung wie Web-Monatstermine.
- [ ] Jeder sichtbare Anfang und jedes sichtbare Ende eines Balkensegments ist
  abgerundet; ein links eckiges/rechts rundes Segment entsteht nicht aus der
  Custom-Farbkennzeichnung oder Fortsetzung allein.
- [ ] Mehrtägige Fortsetzungen behalten vorhandene `‹`/`›`-Hinweise und bleiben
  beidseitig abgerundet.
- [ ] Termine ohne individuelle Terminfarbe behalten ihr bisheriges Aussehen.
- [ ] Opaque, teiltransparente und vollständig transparente individuelle Farben
  behalten ihre Alpha-Semantik.
- [ ] Uhrzeitgebundene Wochen-/Tagesblöcke, Suche, Details und Widgets bleiben
  funktional und visuell unverändert.
- [ ] Der Text bleibt in hellen und dunklen Designs lesbar und wird in kompakten
  Monats- und Wochenbalken nicht durch den Rand oder Fortsetzungszeichen
  verdeckt.
- [ ] Die Änderung ändert weder Farbpicking noch gespeicherte Farbdaten,
  Datenmodell, API, Synchronisierung, Kalenderzugehörigkeit oder Berechtigungen.

## Prüfplan

1. Android-Renderingtests um Szenarien für individuell gefärbte Monatsbalken und
   Wochen-Ganztagsbalken erweitern: ohne individuelle Farbe, mit individueller
   Farbe, teilweise transparent und vollständig transparent.
2. Android-Renderingtests für eintägige, mehrtägige sowie links/rechts
   fortgesetzte Segmente ergänzen. Prüfen, dass kein interner Kalenderfarbmarker
   mehr vorhanden ist und beide Enden gleich gerundet erscheinen.
3. Android-Aufnahmen in heller und dunkler Darstellung sowie bei kompakter
   Monatsdichte und eingeschränkter Breite vergleichen.
4. Web-Playwright-Abdeckung für Month-View- und TimeGrid-Week-All-Day-Events
   ergänzen. Klassen, berechnete Border-Breiten, Border-Radius und sichtbare
   Fortsetzungszeichen prüfen.
5. Web-Visualtest in heller und dunkler Darstellung einschließlich vollständig
   transparenter individueller Farbe und schmalem Viewport.
6. Regression prüfen: Uhrzeitgebundene Android-/Web-Blöcke, ungefärbte Termine,
   Suche, Details und Widgets bleiben unverändert.
7. Nach Implementierungsfreigabe nur die kleinste betroffene
   Android-Renderingtest-Auswahl und Playwright-Spezifikation ausführen;
   erforderlichenfalls auf die vorhandenen relevanten Android-/Web-Prüfsuiten
   erweitern.

## Vollständiges verfügbares Interviewprotokoll

Das Protokoll enthält die Originalnotiz und alle in dieser Session sichtbaren
Fragen und Nutzerantworten in der ursprünglichen Reihenfolge. Formularantworten
werden in der vom Formular gelieferten Schreibweise wiedergegeben.

<details>
<summary>Interview Q1–Q9 und Bestätigung des gemeinsamen Verständnisses</summary>

### Assistent – Originalnotiz und Runde 1

```text
Ich prüfe zuerst die vorhandenen Monats- und Wochenansichten sowie die Terminologie, damit wir die offenen Entscheidungen auf konkrete Befunde begrenzen.

Der Code bestätigt den Kernbefund: Monatsbalken und Ganztagsbalken der Wochenansicht verwenden dieselbe Komponente und zeigen bei individueller Terminfarbe aktuell Fläche, dünnen Kalenderfarbrand und zusätzlichen linken Marker. Meine erste Fragerunde fokussiert daher die gewünschte Vereinheitlichung.
```

❓ **Q1 – Grunddarstellung in Monat und Wochen-Ganztagsleiste:** Soll die individuelle Terminfarbe künftig nur die Fläche färben und die Kalenderfarbe nur als äußeren Rand darstellen – also ohne den zusätzlichen 3-dp-Farbstrich im linken Inneren?

➡️ Empfehlung: Ja. Das beseitigt die doppelte Kalenderkennzeichnung im kompakten Balken und passt zur bestehenden Trennung „Kalenderfarbe = Rand, individuelle Terminfarbe = Fläche“.

---

❓ **Q2 – Ecken bei mehrtägigen Balken:** Soll ein sichtbar beginnender bzw. endender Balken beidseitig abgerundet sein, während Fortsetzungen über eine Wochen-/Seitenkante mit der vorhandenen `‹`/`›`-Markierung und dennoch abgerundeten Ecken dargestellt werden? Alternativen wären: flache Fortsetzungskante bewusst beibehalten oder ein komplett neues Fortsetzungszeichen/Ende definieren.

➡️ Empfehlung: Ja – beide sichtbaren Enden abgerundet, Fortsetzung durch `‹`/`›`; die aktuelle links eckige/rechts runde Mischung aus dem Screenshot wird vermieden.

---

❓ **Q3 – Geltungsbereich:** Gilt diese Korrektur ausschließlich für die Android-Monatsansicht und die Android-Ganztagszeile der Wochenansicht? Soll der zeitgebundene Wochenblock weiter so dargestellt werden wie heute?

➡️ Empfehlung: Ja. Beide betroffenen Varianten teilen dieselbe `CalendarSpanBars`-Komponente; die uhrzeitbasierten Wochenblöcke sind ein anderer Darstellungstyp und bleiben zunächst unverändert.

---

❓ **Q4 – Plattformvergleich:** Soll die Web-Kalenderdarstellung aus diesem Vorgang ausgeschlossen bleiben, da die Screenshots und das Problem die Android-App zeigen?

➡️ Empfehlung: Ja. Das hält diesen Issue übersichtlich; Web- oder weitere Client-Parität wird nicht automatisch erweitert.

---

❓ **Q5 – Ungefärbte Termine und Transparenz:** Sollen Termine ohne individuelle Terminfarbe sowie Alpha-/Transparenzwerte unverändert bleiben?

➡️ Empfehlung: Ja. Nur die Geometrie/Kennzeichnung individuell gefärbter Balken ändert sich; vorhandene Kalenderfarben, Transparenz und Termine ohne individuelle Farbe behalten ihr Verhalten.

Bitte bestätige jede Empfehlung mit „Ja“ oder beschreibe Abweichungen. Ich werde aus den Antworten die nächste Fragerunde ableiten.

### Nutzer – Antwort A1–A5

```text
q1_basisdarstellung=Ja, q1_notiz=, q2_ecken=Ja, q2_notiz=, q3_scope=Ja, q3_notiz=, q4_web=Web ebenfalls einschließen, q4_notiz=, q5_unchanged=Ja, q5_notiz=
```

### Assistent – Runde 2

```text
Die Visualisierung ist für Android geklärt; du hast Web zusätzlich aufgenommen. Ich prüfe jetzt dessen Monats- und Wochen-Ganztagsdarstellung, damit die nächste Runde nur echte Plattformunterschiede behandelt.

Im Web ist die Ursache parallel sichtbar: Monats-Ereignisse haben bei individueller Farbe einen 3-px-linken Kalenderfarbrand plus 1-px-Rand; Mehrtagesenden werden absichtlich eckig gemacht. Die Wochen-Ganztagsleiste nutzt dagegen keine angepasste Monatsregel.
```

❓ **Q6 – Web-Regel für Monatsansicht:** Soll die Web-Monatsansicht dieselbe Grundregel wie Android bekommen: individuelle Terminfarbe als Fläche, gleichmäßiger 1-px-Außenrand in Kalenderfarbe, kein verdickter linker Rand, beidseitig abgerundete Enden?

➡️ Empfehlung: Ja. So sieht das Web genauso aus wie die bestätigte Android-Regel und vermeidet die aktuelle doppelte, asymmetrische Betonung links.

---

❓ **Q7 – Web-Regel für Wochen-Ganztagszeile:** Soll die Ganztags-/horizontal dargestellte Zeile in der Web-Wochenansicht dieselbe Darstellung wie die Monatsansicht erhalten?

➡️ Empfehlung: Ja. Diese Zeile entspricht dem zweiten bemängelten Darstellungstyp auf Android; Uhrzeitblöcke im Stundenraster bleiben davon unberührt.

---

❓ **Q8 – Web-Mehrtagssprünge:** Sollen auch im Web sichtbare Fortsetzungen über einen Wochenrand beidseitig abgerundete Segmente und die vorhandenen `‹`/`›`-Hinweise verwenden, statt an der Fortsetzungsseite eckig abzuschneiden?

➡️ Empfehlung: Ja. Das überträgt deine bestätigte Q2-Eckenentscheidung konsistent auf Web; `‹`/`›` zeigen weiterhin, dass der Termin außerhalb des sichtbaren Segments weiterläuft.

---

❓ **Q9 – Übrige Web-Uhrzeitansichten:** Bleiben einzelne Termine im Web-Stundenraster der Wochen- und Tagesansicht unverändert?

➡️ Empfehlung: Ja. Der Issue betrifft horizontale Labels in Monat und Ganztagszeile, nicht die Vertikalgeometrie von zeitgebundenen Terminblöcken.

Bitte bestätige oder ergänze diese Entscheidungen.

### Nutzer – Antwort A6–A9

```text
q6_web_month=Ja, q6_notiz=, q7_web_week_allday=Ja, q7_notiz=, q8_web_continuation=Ja, q8_notiz=, q9_web_timed=Ja, q9_notiz=
```

### Assistent – Bestätigung des gemeinsamen Verständnisses

**Gemeinsames Verständnis – bitte bestätigen**

Aus deiner Originalnotiz „Custom color label darstellung verändern in monatsansicht. Cusotm label ist links eckig und auf der rechten seite rund. - Cusotm color label für ganztagestermin in wochenansicht ist auch häßlich“ und den zwei beigefügten Screenshots habe ich Folgendes festgehalten:

- Fachbegriffe: „Custom color label“ entspricht der bestehenden **Individuellen Terminfarbe**. Die **Kalenderfarbe** bleibt ein getrenntes Merkmal der Kalenderzugehörigkeit.
- Betroffen sind Android **und Web**.
- Enthalten sind nur horizontale Terminbalken in der Monatsansicht sowie Ganztags-/mehrtägige Balken der Wochenansicht.
- Individuelle Terminfarbe = Balkenfläche; Kalenderfarbe = gleichmäßiger äußerer 1-px-Rand. Der zusätzliche dicke bzw. innere linke Marker entfällt.
- Beide Enden eines sichtbaren Balken-Segments werden abgerundet. Bei Fortsetzungen über eine Wochen-/Ansichtsgrenze bleiben `‹`/`›`; die Fortsetzungsseite wird nicht eckig.
- Termine ohne individuelle Terminfarbe bleiben unverändert.
- Alpha- und Transparenzwerte der individuellen Terminfarbe bleiben exakt erhalten.
- Uhrzeitgebundene Wochen-/Tagesblöcke sowie Suche, Details und Widgets sind nicht Teil dieses Vorgangs.
- Dies ist eine reine UI-Darstellungsänderung: Farbauswahl, Datenmodell, Synchronisierung, Kalenderzugehörigkeit und Berechtigungen bleiben unverändert.
- Ein ADR ist nicht angezeigt, weil die Entscheidung leicht umkehrbar ist und keine schwer reversible Architekturentscheidung trifft.

Bisher wurden keine Dateien geändert, kein Issue veröffentlicht und keine Implementierung begonnen.

### Nutzer – Bestätigung A10

```text
shared_understanding=Ja, correction=
```

</details>
