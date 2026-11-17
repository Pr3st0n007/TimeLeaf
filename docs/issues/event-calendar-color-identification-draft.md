# Kalenderzugehörigkeit trotz individueller Terminfarbe sichtbar halten

## Ziel-Repository und Freigabegrenzen

Vorgesehenes Ziel: `Pr3st0n007/TimeLeaf` (`https://github.com/Pr3st0n007/TimeLeaf`). Das Repository und seine Sichtbarkeit müssen vor der Veröffentlichung erneut zusammen mit dem vollständigen Entwurf bestätigt werden. Die spätere Freigabe zur Veröffentlichung autorisiert weder Implementierung noch Issue-Schließung.

Es sind keine Issue-Kommentare geplant; das vollständige verfügbare Interviewprotokoll steht unten.

## Datenschutzprüfung

Die Notiz und das Interview enthalten Produkt- und UI-Wünsche, aber keine Namen, Zugangsdaten oder andere personenbezogenen Angaben. Der aktuell im Gespräch verwendete Screenshot zeigt ausschließlich die TimeLeaf-Oberfläche und Inventartermine; er ist nicht als Issue-Anhang vorgesehen. Es wurden keine Inhalte redigiert. Die Sichtbarkeit des vorgesehenen Repositories ist vor Veröffentlichung ausdrücklich zu bestätigen.

## Originalnotiz

```text
- Wenn eine custom terminfarbe
     ausgewählt wird, soll es trotzdem noch die möglichkeit geben den kalender
     zu identifizieren (rand mit farbe des kalenders? Straffiert mit farben des
     kalenders?
```

Korrekturnotiz des Nutzers vom 18. November 2026:

```text
Bei custom color soll nicht mehr der hintergrund eingefärbt werden. Ich möchte dass der strich in der custom label farbe ist und der strich wiederum von der eigentlichen Kalenderfarbe umrandet ist
```

## Problem und Ziel

Wird für einen Termin eine individuelle Terminfarbe gewählt, soll die Zugehörigkeit zu seinem Kalender weiterhin erkennbar sein. Die Terminfarbe und die Kalenderfarbe sind zwei getrennte Merkmale: Die individuelle Farbe gestaltet den Termin, während die Kalenderfarbe seine Kalenderzugehörigkeit kennzeichnet.

Derzeit gibt es dafür keine konsistente Darstellung. Je nach Client und Oberfläche wird eine der Farben ignoriert oder ersetzt die andere. Das ursprüngliche Konzept färbte die Android-Tageskarte bei einer individuellen Farbe dezent ein. Die Korrekturnotiz verwirft diese Flächentönung ausdrücklich: Der Kartenhintergrund bleibt neutral, die individuelle Farbe liegt im Strich, und der Strich wird von der Kalenderfarbe umrandet. Das Ziel ist, beide Merkmale auf allen vereinbarten sichtbaren Terminoberflächen beizubehalten, ohne Kalenderzugehörigkeit, Berechtigungen oder gespeicherte Farbdaten zu verändern.

## Nachvollziehen und Ist-/Soll-Verhalten

Dies ist ein Darstellungswunsch, kein berichteter Laufzeitfehler.

1. Einen Termin in einem Kalender anlegen oder bearbeiten und eine individuelle Terminfarbe aktivieren.
2. Den Termin in Web und Android in Kalender-, Such-, Detail- und Widgetdarstellungen betrachten.
3. Die dargestellte Terminfarbe und die Kennzeichnung des zugehörigen Kalenders vergleichen.

**Ist, aus dem lokalen Code abgeleitet:** Im lokalen Arbeitsstand nutzen Web- sowie Android-Monats-, Wochen- und Mehrtagesblöcke bei individueller Terminfarbe bereits eine Terminfarbfläche mit Kalenderfarbkennung. Die Android-Tageskarte tönt die Fläche jedoch dezent in individueller Farbe und verwendet den Kalenderstreifen links. Das Agenda-Widget verwendet Kalenderstreifen plus separaten Terminfarbpunkt. Diese letzten beiden Zuordnungen widersprechen der bestätigten Korrektur.

**Soll:** Bei individueller Terminfarbe bleibt diese als Terminfarbe sichtbar; zusätzlich bleibt die Kalenderfarbe als Rand, Streifen oder separate Kalenderfarbmarkierung erkennbar. In der Android-Tagesagenda und im Android-Agenda-Widget bleibt der Hintergrund neutral: Der linke Terminstrich wird in individueller Farbe gefüllt und von der Kalenderfarbe umrandet. Ohne individuelle Farbe bleibt die Kalenderfarbe die Hauptfarbe. Die Markierung muss auch in kompakten und mehrtägigen Darstellungen eindeutig zugeordnet sein.

## Bestätigtes Konzept

- In Kalenderblöcken bleibt die individuelle Terminfarbe die Fläche; ein schmaler Streifen oder Rand in Kalenderfarbe kennzeichnet zusätzlich den Kalender. Schraffuren werden nicht verwendet. [Q1/A1]
- **Korrektur:** In der Android-Tagesagenda und in gleichartigen linken Terminstrichen des Android-Agenda-Widgets bleibt der Hintergrund bei gesetzter individueller Farbe neutral. Der Strich wird in der individuellen Farbe gefüllt und außen von der Kalenderfarbe umrandet. [Korrektur Q1/A1]
- Die bisherige dezente Tönung der Android-Tageskarte in individueller Farbe aus Q3/A2 wird damit aufgehoben. Sie bleibt nicht Teil des finalen Konzepts. [Korrektur A1]
- Kompakte Suchergebnisse zeigen weiterhin einen Kalenderfarbstreifen/-rand plus einen eigenen Punkt in der individuellen Terminfarbe. Das Monatswidget behält seine getrennten Kalender- und Terminfarbmarker. [Q6/A3]
- Das Agenda-Widget ist von der Korrektur ausdrücklich betroffen: Statt Kalenderfarbstreifen plus separatem Terminfarbpunkt verwendet es den linken Strich mit individueller Füllung und Kalenderfarbumrandung. [Korrektur Q2/A1]
- Die individuelle Terminfarbe wird auch in den vereinbarten Ansichten sichtbar, die sie aktuell ignorieren. [Q5/A3]
- Ohne individuelle Farbe bleibt das bisherige Verhalten erhalten: Kalenderfarbe als Hauptfarbe, ohne redundante Zusatzmarkierung. Im Agenda-Widget und in der Tageskarte zeigt der Strich vollständig die Kalenderfarbe. [Q7/A3, Korrektur Q3/A1]
- Transparenz der individuellen Farbe bleibt erhalten, auch bei vollständig transparenter Farbe; die Kalenderkennzeichnung wird nicht als Ersatzfarbe verwendet. [Q8/A4]
- **Klarstellung nach Korrektur:** Auch bei der neuen Strichdarstellung wird der Strich exakt mit dem gewählten Alpha-Wert gefüllt. Eine vollständig transparente Füllung bleibt vollständig transparent; nur die Kalenderfarbumrandung bleibt sichtbar. [Korrektur A2]
- Wo der Kalendername verfügbar ist, wird er auch in der zugänglichen Beschriftung des Termineintrags genannt. Dafür wird kein zusätzlicher sichtbarer Text in dichten Kalenderblöcken hinzugefügt. Bestehende Sichtbarkeits- und Berechtigungsgrenzen bleiben unverändert. [Q9/A4]
- In Termindetails bleibt die vorhandene Kalenderidentifikation erhalten: Web zeigt bereits Kalendername und Kalenderfarbe separat; Android zeigt den Kalendernamen. [Q4/A2]

## Umfang und Ausschlüsse

**Eingeschlossen:**

- Web-Kalenderansichten und deren mehrtägige Balken, Suchergebnisse und Termindetails.
- Android-Monats-, Wochen- und Tagesansichten einschließlich Tagesagenda und mehrtägiger Balken, Suchergebnisse, Termindetails sowie Agenda- und Monatswidgets.
- Die Darstellung der individuellen Terminfarbe in Ansichten, die sie aktuell ignorieren.
- Zugängliche Beschriftungen mit Kalendername, sofern dieser im jeweiligen autorisierten Kontext verfügbar ist.

**Ausgeschlossen:**

- Änderungen am Farbpicking, an Kalenderfarben oder Kalenderverwaltung.
- Änderungen an API-, Datenbank- oder Synchronisierungsverträgen sowie an der Kalenderzugehörigkeit eines Termins.
- Aufgabenfarben, neue Farbauswahlmöglichkeiten, Berechtigungsänderungen oder Offenlegung von Kalendernamen, die bisher nicht verfügbar sind.
- Eine zusätzliche sichtbare Kalendernamen-Zeile in dichten Terminblöcken.

Die Festlegung „alle Stellen“ meint die oben aufgezählten sichtbaren Termindarstellungen in beiden Clients, nicht sämtliche Farbflächen der Anwendung. [Q2/A1, Q4/A2]

## Lokale Codebefunde

Stand: lokaler Arbeitsstand auf `create-first-release`, nicht unabhängig gegen den veröffentlichten Hauptbranch verifiziert. Das Arbeitsverzeichnis enthält bereits uncommittete Änderungen in Android-Kalenderdateien und Widget-Arbeiten. Die aktuelle Farbdarstellung kann daher teilweise einer früheren, inzwischen korrigierten Variante entsprechen. Diese Codebefunde sind als Baseline für die spätere unabhängige Entwicklerprüfung gedacht; vorhandene Änderungen sind zu erhalten und nicht als Teil dieses Issue-Entwurfs zu publizieren oder zurückzurollen.

- [`CalendarClient.tsx`](../../apps/web/src/components/CalendarClient.tsx#L365): Im lokalen Stand verwendet der Web-Kalender die individuelle Terminfarbe als Fläche und die Kalenderfarbe als Rand, wenn `label_color` gesetzt ist.
- [`EventSearch.tsx`](../../apps/web/src/components/calendar/EventSearch.tsx#L133): Das Web-Suchergebnis zeigt lokal bereits Kalenderfarbstreifen und separaten Terminfarbpunkt.
- [`EventDetailDialog.tsx`](../../apps/web/src/components/calendar/EventDetailDialog.tsx#L229): Web-Termindetails zeigen die Terminfarbe am Titel und Kalenderfarbe samt Kalendername separat. Diese Kalenderidentifikation soll erhalten bleiben.
- [`CalendarScreen.kt`](../../android/app/src/main/kotlin/com/timeleaf/ui/calendar/CalendarScreen.kt#L1625), [`WeekView.kt`](../../android/app/src/main/kotlin/com/timeleaf/ui/calendar/WeekView.kt#L612) und [`CalendarSpanBars.kt`](../../android/app/src/main/kotlin/com/timeleaf/ui/calendar/CalendarSpanBars.kt#L55): Im lokalen Stand verwenden Android-Monats-, Wochen- und Mehrtagesblöcke die individuelle Farbe als Fläche mit separater Kalenderkennzeichnung.
- [`CalendarScreen.kt`](../../android/app/src/main/kotlin/com/timeleaf/ui/calendar/CalendarScreen.kt#L1920): `EventCard` tönt die Kartenfläche aktuell mit acht Prozent der individuellen Terminfarbe und rendert den linken 4-dp-Streifen in Kalenderfarbe. Genau diese Zuordnung wird von der Korrekturnotiz aufgehoben.
- [`CalendarScreen.kt`](../../android/app/src/main/kotlin/com/timeleaf/ui/calendar/CalendarScreen.kt#L2190): Android-Suchergebnisse zeigen im lokalen Stand einen Kalenderstreifen und, bei individueller Farbe, einen separaten Terminfarbpunkt.
- [`EventDetailScreen.kt`](../../android/app/src/main/kotlin/com/timeleaf/ui/event/EventDetailScreen.kt#L560): Android-Termindetails zeigen den Kalendernamen als Metadatum.
- [`AgendaWidget.kt`](../../android/app/src/main/kotlin/com/timeleaf/ui/widgets/AgendaWidget.kt#L261): Das Android-Agenda-Widget rendert derzeit einen Streifen in Kalenderfarbe und einen separaten Punkt in individueller Farbe. Die Korrektur verlangt stattdessen eine individuelle Strichfüllung mit Kalenderfarbumrandung.
- [`MonthCalendarWidget.kt`](../../android/app/src/main/kotlin/com/timeleaf/ui/widgets/MonthCalendarWidget.kt#L578): Das Android-Monatswidget führt im lokalen Stand Kalender- und individuelle Terminfarbe getrennt; seine kompakte Markerlogik bleibt von der Agenda-Widget-Korrektur unberührt.
- [`color-alpha-compatibility.md`](../color-alpha-compatibility.md): Kalender- und individuelle Terminfarben unterstützen `#RRGGBB` und `#RRGGBBAA`; vollständig transparente individuelle Terminfarben bleiben ausdrücklich ausgewählte Farben und sind von der Deaktivierung individueller Farbe zu unterscheiden.

## Begriffe und Entscheidungsstand

### Glossar-Snapshot

Quelle: [`GLOSSARY.md`](../../GLOSSARY.md) im lokalen Workspace. Die beiden Einträge wurden im Rahmen dieses Interviews ergänzt und sind uncommitted; ein veröffentlichter Repository-Link wird nicht behauptet.

> **Calendar Color (Kalenderfarbe)**: A color associated with a calendar that visually identifies that calendar and its events. An event's individual label color does not change this association.
>
> **Event Label Color (Individuelle Terminfarbe)**: An optional color assigned to an individual event for visual distinction. It does not change which calendar the event belongs to.

### ADR

Kein ADR vorgeschlagen: Die Darstellung ist leicht umkehrbar und begründet keine schwer reversible Architekturentscheidung. Es gibt keine offenen fachlichen Entscheidungen aus dem Interview; technische Details zur Umsetzung bleiben Gegenstand einer späteren unabhängigen Entwicklerprüfung.

## Abwägungen und offene technische Punkte

- Ein schmaler Rand/Streifen erhält die Kalenderzugehörigkeit, ohne die individuelle Terminfläche zu ersetzen. Die Schraffur aus der Originalnotiz wurde zugunsten einer klaren, platzsparenden Markierung verworfen. [Q1/A1]
- Bei Tagesagenda und Agenda-Widget trägt ein zweischichtiger Strich beide Bedeutungen: individuelle Füllung innen, Kalenderfarbe außen. Suchergebnisse und Monatswidget behalten ihre kompakte Marker-plus-Punkt-Darstellung. [Korrektur Q1/A1, Q6/A3]
- In Ansichten, die individuelle Farbe bisher ignorieren, muss sie künftig ebenfalls sichtbar werden, statt nur eine Kalenderkennung hinzuzufügen. [Q5/A3]
- Alpha-Werte dürfen nicht durch opaque Fallbacks überschrieben werden. Insbesondere bei vollständig transparenter individueller Farbe bleibt die Kalenderkennung als getrennte Markierung bestehen. [Q8/A4]
- Kalendername in zugänglichen Beschriftungen ist nur dann zulässig, wenn er im jeweiligen autorisierten Kontext bereits verfügbar ist; keine neue Berechtigung und kein zusätzlicher Abruf aus nicht sichtbaren Daten. [Q9/A4]
- Der neutrale Android-Kartenhintergrund ist die bewusste Korrektur des früheren Tönungskonzepts. Monate und Wochen behalten dagegen die Terminfarbe als Fläche mit Kalenderkennzeichnung. [Korrektur Q1/A1, Korrektur Q2/A1]
- Während der Implementierung sind Textkontrast, kleine Terminblöcke, überlappende Termine und beide Farbsignale in hellem und dunklem Design zu prüfen. Die genaue Breite der Kalenderfarbumrandung ist ein technisches Detail, solange die individuelle Strichfüllung und die äußere Kalenderkennung erkennbar bleiben.

## Verifizierbare Abnahmekriterien

- [ ] Bei individuell gefärbten Web-Kalenderterminen bleibt die individuelle Farbe die Fläche; ein sichtbarer Rand oder Streifen in Kalenderfarbe macht die Kalenderzugehörigkeit zusätzlich erkennbar.
- [ ] Android-Monats-, Wochen- und Mehrtagesbalken zeigen die individuelle Terminfarbe als Fläche und behalten eine getrennte Kennzeichnung in Kalenderfarbe.
- [ ] Android-Tageskarten bleiben bei individueller Terminfarbe neutral; der linke Strich zeigt die individuelle Farbe und wird außen von der Kalenderfarbe umrandet.
- [ ] Gleichartige linke Terminstriche im Android-Agenda-Widget folgen derselben Zuordnung: individuelle Füllung, Kalenderfarbumrandung, neutraler Eintragshintergrund.
- [ ] Web- und Android-Suchergebnisse zeigen bei individueller Terminfarbe eine Kalenderfarbmarkierung und zusätzlich einen separaten Punkt in individueller Terminfarbe. Das Android-Monatswidget behält seine getrennten Kalender- und Terminfarbmarker.
- [ ] Web-Termindetails zeigen weiterhin Terminfarbe und Kalendername/-farbe getrennt; Android-Termindetails behalten die vorhandene Kalendernamenanzeige.
- [ ] Individuelle Terminfarbe wird auf allen eingeschlossenen Oberflächen dargestellt, auch in den Android-Ansichten und Widgets, die sie bisher ignorieren.
- [ ] Termine ohne individuelle Farbe behalten ihre bestehende Darstellung mit Kalenderfarbe als Hauptfarbe und erhalten keine zusätzliche redundante Markierung.
- [ ] Opaque, teiltransparente und vollständig transparente individuelle Farben behalten ihre Alpha-Semantik; ein transparenter Strich wird nicht durch Kalenderfarbe ersetzt. Bei vollständig transparenter Füllung bleibt die Kalenderfarbumrandung sichtbar.
- [ ] Zugängliche Beschriftungen benennen den Kalender, sofern dessen Name in der Oberfläche verfügbar und für die betrachtende Person sichtbar ist. Farbige Markierungen sind nicht die einzige zugängliche Information.
- [ ] Bestehende Berechtigungen, Sichtbarkeitsregeln, Kalenderzugehörigkeit, gespeicherte Farbdaten und Verhalten des Farbpickers bleiben unverändert.
- [ ] Text bleibt in hellen und dunklen Designs lesbar; Farbmarkierungen und Bezeichnungen überlappen oder schneiden sich nicht in kompakten und mehrtägigen Ansichten.

## Prüfplan

1. Web: fokussierte Playwright-Abdeckung für Kalenderblock/-rand, individuelle Farbe, fehlende individuelle Farbe, Suchergebnis, Termindetails und mehrtägige Balken. Das bestehende E2E-Testverzeichnis ist `tests/e2e`; ein dedizierter Farbidentifikationstest ist noch nicht vorhanden.
2. Android-Kalender und Suche: fokussierte Renderingtests für Monat, Woche, Tag, Mehrtagesbalken und Suchzeile, einschließlich Kalenderfarbe allein sowie Kalender- und individueller Farbe zusammen. Für Tageskarten ausdrücklich neutralen Kartenhintergrund und individuelle Strichfüllung mit Kalenderfarbumrandung prüfen.
3. Android-Widgets: Rendering-/Datenprojektionstests für Agenda- und Monatswidget; beide Farben müssen bei individuell gefärbten Terminen getrennt prüfbar sein. Der linke Agenda-Widget-Strich soll die neue gefüllt-plus-umrandet-Zuordnung verwenden; bestehende getrennte Marker im Monatswidget bleiben getrennt prüfbar.
4. Alpha und Kontrast: Farben ohne Alpha, mit Teiltransparenz und vollständig transparent sowie helle/dunkle Darstellung prüfen. Vorhandene Alpha-Vertrags- und Parsingtests erweitern, statt eine parallele Farbsemantik einzuführen.
5. Barrierefreiheit: zugängliche Beschriftung mit Kalendernamen bei verfügbaren Daten prüfen; bei nicht verfügbarem Namen weder falsche Zuordnung noch zusätzliche Offenlegung.
6. Geeignete bestehende Android-Testbereiche umfassen [`DesignRenderingTest.kt`](../../android/app/src/test/kotlin/com/timeleaf/ui/design/DesignRenderingTest.kt), [`ColorParsingTest.kt`](../../android/app/src/test/kotlin/com/timeleaf/ui/calendar/ColorParsingTest.kt), [`AgendaWidgetColorTest.kt`](../../android/app/src/test/kotlin/com/timeleaf/ui/widgets/AgendaWidgetColorTest.kt) und [`MonthWidgetRenderingTest.kt`](../../android/app/src/test/kotlin/com/timeleaf/ui/widgets/MonthWidgetRenderingTest.kt). Bereits vorhandene lokale Änderungen an Widgettests und Widgets sind zu erhalten und zu integrieren.
7. Geplante gezielte Verifikation nach Implementierungsfreigabe: passende Playwright-Spezifikation ausführen, anschließend Android-Unit-Tests für die betroffenen Render-/Widgetbereiche. In diesem Interview wurden keine Featuretests ausgeführt.

## Vollständiges verfügbares Interviewprotokoll

Die Originalnotiz steht oben. Nachfolgend stehen alle sichtbaren Interviewfragen und Nutzerantworten in der ursprünglichen Reihenfolge. Formularantworten sind in der vom Formular gelieferten Schreibweise wiedergegeben; Tippfehler wurden nicht korrigiert. Es gab keine geplanten Issue-Kommentare.

Die Korrekturantworten am Ende ersetzen ausdrücklich die frühere Tageskarten-Tönung und die frühere Agenda-Widget-Regel. Die ursprünglichen Aussagen bleiben als Evidenz erhalten.

<details>
<summary>Interview Q1–Q9 und Bestätigung des gemeinsamen Verständnisses</summary>

### Assistent – Runde 1

Die Originalnotiz habe ich als Anforderung verstanden, die Kalenderzugehörigkeit trotz individuell gesetzter Terminfarbe sichtbar zu halten. Im Code wird im Web-Kalender die individuelle Farbe für Fläche **und** Rand des Termins verwendet, sodass die Kalenderfarbe dort verschwindet. Android ist je nach Ansicht uneinheitlich: Monats- und Wochenansichten nutzen die Kalenderfarbe, die Tagesagenda hingegen die individuelle Terminfarbe. In der Termin-Detailansicht werden Kalendername und Kalenderfarbe separat angezeigt. Die Glossardatei definiert diese Farbbegriffe bisher nicht.

❓ **Q1 – Kalenderfarbe als zweites Merkmal:** Wenn eine individuelle Terminfarbe gesetzt ist, wie soll die Kalenderfarbe am Termin erkennbar bleiben?

➡️ Empfehlung: ein schmaler, durchgehender Farbstreifen am linken Rand des Termins; die individuelle Farbe bleibt die Fläche. Das ist bei kleinen Kalendereinträgen klarer als eine Schraffur und verändert die gewählte Terminfarbe am wenigsten.

❓ **Q2 – Geltungsbereich:** Welche Ansichten sollen dieses Verhalten erhalten? Die Kalenderzugehörigkeit könnte nur im eigentlichen Kalender sichtbar gemacht werden oder auch in Suchergebnissen, Detailansichten und Widgets.

➡️ Empfehlung: die Hauptkalenderansichten im Web und in Android konsistent behandeln; Suche, Detailansicht und Widgets außerhalb des Umfangs lassen, sofern du diese nicht ausdrücklich einschließen möchtest.

Formularoptionen Q1: „Schmaler Streifen links (Empfehlung)“, „Rand/Umriss in Kalenderfarbe“, „Schraffur mit Kalenderfarbe“, „Andere Darstellung“.

Formularoptionen Q2: „Hauptkalender in Web und Android (Empfehlung)“, „Alle Stellen: Kalender, Suche, Details und Widgets“, „Nur Web-Hauptkalender“, „Nur Android-Hauptkalender“, „Andere Auswahl“.

### Nutzer – Antwort A1 zu Q1–Q2

```text
calendar_marker=schmelaer streifen links ist gut - aber wie zeigen wir es in der Tageaansicht?, scope=all_surfaces
```

### Assistent – Runde 2

**Q3 – Android-Tagesansicht:** Ich habe die Tagesansicht geprüft: Ein Termin erscheint dort als weiße Karte mit einem 4-dp-Farbstreifen links. Der Streifen zeigt derzeit die individuelle Terminfarbe, falls vorhanden; sonst die Kalenderfarbe.

➡️ Empfehlung: Den linken Streifen immer für die Kalenderfarbe verwenden und bei individueller Terminfarbe zusätzlich die Kartenfläche dezent in dieser Terminfarbe tönen. So bleiben beide Farben erkennbar, ohne die Lesbarkeit des Textes zu beeinträchtigen. In den dicht belegten Kalenderblöcken kann die individuelle Farbe die Fläche und die Kalenderfarbe den Rand bilden.

❓ Soll die Tagesansicht diese Zuordnung übernehmen?

---

**Q4 – „Alle Stellen“ konkretisieren:** Ich würde „alle Stellen“ auf die Event-Darstellungen in beiden Clients begrenzen: Kalenderansichten (einschließlich mehrtägiger Balken), Suchergebnisse, Termindetails und Android-Widgets. Termin-Farbpicker und Kalenderverwaltung wären nicht betroffen. In Termindetails, die Kalendername und -farbe bereits separat zeigen, bliebe diese Kennzeichnung erhalten.

➡️ Empfehlung: ja, genau diese sichtbaren Termin-Darstellungen einschließen und die Bearbeitungs-/Verwaltungsoberflächen ausnehmen. Passt das?

Formularoptionen Q3: „Dezente Tönung der Kartenfläche (Empfehlung)“, „Kleiner Punkt in individueller Terminfarbe neben dem Titel“, „Andere Darstellung“.

Formularoptionen Q4: „Ja, diese Bereiche einschließen (Empfehlung)“, „Nein, Umfang anpassen“.

### Nutzer – Antwort A2 zu Q3–Q4

```text
day_view_representation=subtle_tint, scope_definition=yes
```

### Assistent – Runde 3

**Runde 3 – einheitliche Farbzuordnung und kompakte Ansichten**

Aus der Codeprüfung ergibt sich noch eine wichtige Folge deiner Auswahl „alle Stellen“: Android-Monats-/Wochenansichten, Android-Suchergebnisse und Widgets zeigen die individuelle Terminfarbe aktuell teils gar nicht; teils zeigen sie nur eine der beiden Farben. Im Web-Suchergebnis gibt es ebenfalls nur einen einzelnen Farbpunkt. Die bestätigte Tagesansichtslösung wäre Kalenderfarbe am Rand/Streifen plus sanfte Tönung der Terminfläche.

❓ **Q5 – Individuelle Farbe in allen Ansichten:** Soll die individuelle Terminfarbe künftig tatsächlich überall sichtbar sein, auch in Ansichten, die sie heute ignorieren? Dann wäre sie bei Kalenderblöcken die Fläche, bei Karten eine dezente Tönung und in kompakten Zeilen ein eigener kleiner Farbpunkt.

➡️ Empfehlung: ja, damit dieselbe Terminfarbe nicht je nach Ansicht verschwindet.

❓ **Q6 – Kompakte Suchergebnisse und Widgets:** Soll dort der Kalenderfarbstreifen/-rand als Kalenderkennung erhalten bleiben und zusätzlich ein kleiner Punkt in der individuellen Terminfarbe erscheinen? So bleiben beide Farben erkennbar, ohne eine kompakte Zeile vollständig einzufärben.

➡️ Empfehlung: ja; bei Terminen ohne individuelle Farbe gibt es nur die Kalenderkennzeichnung.

❓ **Q7 – Termine ohne individuelle Farbe:** Soll für solche Termine die bisherige Darstellung mit der Kalenderfarbe als Hauptfarbe unverändert bleiben, ohne zusätzliche, redundante Kalender-Markierung?

➡️ Empfehlung: ja.

Formularoptionen Q5: „Ja, konsistent in allen eingeschlossenen Ansichten (Empfehlung)“, „Nein, vorhandenes Verhalten dort beibehalten“, „Andere Regel“.

Formularoptionen Q6: „Kalenderstreifen plus Punkt für individuelle Terminfarbe (Empfehlung)“, „Zwei Punkte: Kalenderfarbe und Terminfarbe“, „Andere Darstellung“.

Formularoptionen Q7: „Ja, bisheriges Verhalten beibehalten (Empfehlung)“, „Nein, zusätzliche Darstellung erwünscht“, „Andere Regel“.

### Nutzer – Antwort A3 zu Q5–Q7

```text
show_custom_color_everywhere=yes, compact_indicators=calendar_stripe_plus_event_dot, no_custom_color_behavior=yes
```

### Assistent – Runde 4

**Runde 4 – Randfälle und Barrierefreiheit**

Die Farbdokumentation des Projekts hält fest, dass individuelle Terminfarben auch Transparenz enthalten können – bis hin zu vollständig transparent. Das spricht dafür, die gewählte Farbe nicht durch eine sichtbare Ersatzfarbe zu überschreiben; die Kalenderkennzeichnung bleibt davon unabhängig sichtbar.

❓ **Q8 – Transparente individuelle Terminfarbe:** Soll die individuelle Farbe auch bei Transparenz unverändert respektiert werden? Bei vollständig transparenter Farbe bliebe also die Fläche ungetönt, während Kalenderstreifen/-rand weiterhin die Kalenderfarbe zeigen.

➡️ Empfehlung: ja; die Kalenderfarbe nicht ersatzweise als Terminfläche verwenden, da das die ausdrückliche Farbwahl verändern würde.

❓ **Q9 – Nicht nur Farbe als Kennzeichnung:** Farbmarkierungen allein sind für manche Menschen nicht unterscheidbar. Soll der zugängliche Name eines Termineintrags, wo der Kalendername verfügbar ist, zusätzlich den Kalender nennen – ohne überall sichtbaren Text hinzuzufügen?

➡️ Empfehlung: ja; sichtbare Kalendernamen bleiben in Suche/Details, und Screenreader-Beschriftungen der Einträge benennen den Kalender, ohne bestehende Sichtbarkeits-/Berechtigungsgrenzen zu erweitern.

Formularoptionen Q8: „Ja, Transparenz respektieren (Empfehlung)“, „Nein, sichtbare Ersatzdarstellung verwenden“, „Andere Regel“.

Formularoptionen Q9: „Ja, ohne zusätzlichen sichtbaren Text (Empfehlung)“, „Nein, bestehende Beschriftungen beibehalten“, „Andere Lösung“.

### Nutzer – Antwort A4 zu Q8–Q9

```text
transparent_event_color=yes, accessible_calendar_name=yes
```

### Assistent – Bestätigung des gemeinsamen Verständnisses

**Gemeinsames Verständnis – bitte prüfen**

Aus deiner Originalnotiz „Wenn eine custom terminfarbe ausgewählt wird, soll es trotzdem noch die möglichkeit geben den kalender zu identifizieren (rand mit farbe des kalenders? Straffiert mit farben des kalenders?“ und deinen Antworten habe ich Folgendes festgehalten:

- Individuelle Terminfarbe und Kalenderfarbe sind zwei getrennte Merkmale. Die GLOSSARY.md enthält jetzt entsprechende Definitionen; keine Implementierung wurde vorgenommen.
- Umfang: sichtbare Termindarstellungen in Web und Android – Hauptkalender einschließlich mehrtägiger Balken, Suche, Termindetails und Android-Widgets. Farbpicker und Kalenderverwaltung bleiben außen vor.
- Bei gesetzter individueller Farbe bleibt diese die Terminfläche beziehungsweise eine dezente Flächentönung. Die Kalenderfarbe bleibt als Rand/Streifen erkennbar. In der Android-Tagesagenda wird der linke Streifen zur Kalenderfarbe und die Kartenfläche dezent in der individuellen Terminfarbe getönt. Kompakte Suchergebnisse und Widgets zeigen Kalenderfarbstreifen plus einen eigenen Punkt in der individuellen Terminfarbe.
- In Ansichten, die individuelle Farben bisher ignorieren, soll diese künftig ebenfalls erscheinen. Ohne individuelle Farbe bleibt die Kalenderfarbe die Hauptfarbe, ohne redundante Zusatzmarkierung.
- Transparenz bleibt erhalten; eine vollständig transparente individuelle Farbe wird nicht durch eine andere Farbe ersetzt. Der Kalenderhinweis bleibt separat sichtbar.
- Zugängliche Beschriftungen nennen den Kalender, wenn dessen Name dort verfügbar ist; sichtbare Zusatztexte und Änderungen an bestehenden Sichtbarkeits-/Berechtigungsgrenzen sind nicht vorgesehen.

Wenn das die gemeinsame fachliche Grundlage ist, erstelle ich als Nächstes den vollständigen Issue-Entwurf mit Originalnotiz, Codebefunden, Abnahmekriterien, Prüfplan und vollständigem Interviewprotokoll. Das wäre **nur die Freigabe zum Entwerfen**: Ich zeige dir den gesamten Entwurf und das vorgesehene Ziel-Repository zur Prüfung; Veröffentlichung, Implementierung und Issue-Schließung benötigen jeweils weiterhin eine eigene ausdrückliche Freigabe.

### Nutzer – Antwort A5

```text
yes
```

### Assistent – Korrekturrunde 1 vom 18. November 2026

Auf dem Screenshot ist die Android-Tagesagenda unter dem Monatskalender zu sehen. Dort wäre nach deiner neuen Notiz die Karte neutral, der linke Strich in der individuellen Terminfarbe und dieser Strich außen in der Kalenderfarbe umrandet. Das widerspricht dem bestehenden Entwurf, der die Kartenfläche dezent färbt und den Strich in Kalenderfarbe zeigt; ich behandle diese Runde deshalb als Korrekturprüfung, noch nicht als Freigabe zur Umsetzung.

❓ **Korrektur Q1 – Zuordnung in der Tageskarte:** Soll bei einer individuellen Terminfarbe die Kartenfläche neutral bleiben; der vorhandene linke Strich erhält die individuelle Terminfarbe und wird ringsum von der eigentlichen Kalenderfarbe umrandet?

➡️ Empfehlung: Ja. Das macht die individuelle Farbe eindeutig am Terminmarker sichtbar und bewahrt gleichzeitig die Kalenderzugehörigkeit, ohne die ganze Karte einzufärben.

❓ **Korrektur Q2 – Geltungsbereich dieser Korrektur:** Gilt diese neue Zuordnung nur für die Android-Tageskarte aus dem Screenshot oder auch für vergleichbare Tages-/Agenda-Karten bzw. Widgetzeilen mit einem solchen linken Strich?

➡️ Empfehlung: Für alle gleichartigen linken Striche in Android-Tagesagenda und Android-Agenda-Widget; Monats- und Wochenblöcke behalten ihre flächenbasierte Darstellung mit Kalenderfarbrand separat.

❓ **Korrektur Q3 – Verhalten ohne individuelle Farbe:** Soll der linke Strich dann wie bisher vollständig die Kalenderfarbe zeigen, ohne zusätzliche Umrandung oder doppelte Kennzeichnung?

➡️ Empfehlung: Ja. Nur mit individueller Terminfarbe entstehen zwei Farbschichten.

❓ **Korrektur Q4 – Vollständig transparente individuelle Farbe:** Soll weiterhin „explizit transparent“ respektiert werden – der Strich hat dann zwar keine sichtbare Füllung, die Kalenderfarbumrandung bleibt aber als Kalenderidentifikation sichtbar?

➡️ Empfehlung: Ja. Die Transparenz wird nicht als „keine individuelle Farbe“ interpretiert.

### Nutzer – Antwort Korrektur A1

```text
q1_day_card=Ja, Kartenfläche neutral; Strich = individuelle Farbe, Umrandung = Kalenderfarbe, q2_scope=Tagesagenda und Agenda-Widget; Monats-/Wochenblöcke wie bisher, q3_no_custom=Ja, Strich vollständig in Kalenderfarbe, q4_transparent=Nein, sichtbare Ersatzfüllung
```

### Assistent – Korrekturrunde 2

Deine bisherigen Antworten A1 dieser Korrekturrunde:
- Tagesagenda und Agenda-Widget: Karten-/Zeilenhintergrund neutral.
- Mit individueller Farbe: linker Strich in individueller Farbe, außen Kalenderfarbumrandung.
- Ohne individuelle Farbe: Strich vollständig in Kalenderfarbe.
- Monats- und Wochenblöcke: bisherige flächenbasierte Darstellung bleibt unverändert.

Das frühere gemeinsame Verständnis sagte noch, vollständig transparente individuelle Farben müssten transparent bleiben. Du hast stattdessen „sichtbare Ersatzfüllung“ gewählt. Das ist eine bewusste Änderung der Bedeutung; wir müssen daher die Ersatzregel festlegen.

❓ **Korrektur Q5 – Sichtbare Ersatzfüllung bei transparenter Custom-Farbe:** Wie soll der Strich bei einer vollständig transparenten individuellen Farbe gefüllt werden?

➡️ Empfehlung: RGB-Wert der gewählten Custom-Farbe vollständig sichtbar (Alpha wird für den Marker auf 100 % gesetzt), während die Kalenderfarbe außen umrandet. So bleibt die gewählte Farbidentität sichtbar, statt ersatzweise die Kalenderfarbe zu verwenden.

### Nutzer – Antwort Korrektur A2

```text
entschuldige. wenn der user transparenz gewählt hat, wird diese natürlichn dargstestellt. also so wie der user es eingetstellt hat
```

### Assistent – Bestätigung der Korrektur

**Gemeinsames Verständnis der Korrektur:**

- Betroffen sind die Android-Tageskarte aus dem Screenshot und gleichartige linke Terminstriche im Android-Agenda-Widget.
- Monats- und Wochenblöcke sowie ihre bisherige flächenbasierte Darstellung bleiben unverändert.
- Ohne individuelle Terminfarbe zeigt der Strich die Kalenderfarbe wie bisher.
- Mit individueller Terminfarbe bleibt der Karten-/Zeilenhintergrund neutral. Der linke Strich wird in der individuellen Terminfarbe gefüllt und außen von der eigentlichen Kalenderfarbe umrandet.
- Transparente individuelle Farben werden exakt mit ihrem Alpha-Wert dargestellt; eine vollständig transparente Füllung wird nicht durch die Kalenderfarbe ersetzt. Die Kalenderfarbumrandung bleibt sichtbar.
- Suchergebnisse, Detailansichten und sonstige bereits im Entwurf beschriebene Farbregeln bleiben unverändert, soweit diese Korrektur sie nicht ausdrücklich betrifft.
- Das ist nur ein aktualisiertes Fachkonzept. Es wurde nichts implementiert, veröffentlicht, committed oder geschlossen.

❓ Ist das die gemeinsame fachliche Grundlage? Bei „Ja“ erstelle ich als Nächstes einen vollständigen, überarbeiteten Issue-Entwurf mit Originalnotiz, Korrektur des vorhandenen Entwurfs, Codebefunden, Abnahmekriterien, Prüfplan und vollständigem Interviewprotokoll.

### Nutzer – Antwort Korrektur A3

```text
shared_understanding=Ja, das ist die gemeinsame fachliche Grundlage, correction=
```

</details>
