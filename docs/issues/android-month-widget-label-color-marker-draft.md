# Android-Monatswidget: Doppelte Farbpunkte bei individuell gefärbten Terminen vermeiden

## Ziel-Repository und Freigabegrenzen

Vorgesehenes Ziel: `Pr3st0n007/TimeLeaf` (`https://github.com/Pr3st0n007/TimeLeaf`).
Repository und Sichtbarkeit sind vor der Veröffentlichung erneut gemeinsam mit
diesem vollständigen Entwurf zu bestätigen. Die spätere Freigabe zur
Veröffentlichung autorisiert weder Implementierung noch Issue-Schließung.

Es sind keine Issue-Kommentare geplant.

## Datenschutzprüfung

Die Notiz und das Interview enthalten keine Zugangsdaten, Kontaktdaten oder
anderen ausdrücklich identifizierbaren personenbezogenen Angaben. Der während
des Interviews verwendete Screenshot zeigt zusätzlich Smartphone-Statusleiste,
Startbildschirm-Symbole und Datum. Er ist daher nicht als Issue-Anhang
vorgesehen. Eine Veröffentlichung des Screenshots würde diese Darstellung
offenlegen und ist vorab zu redigieren oder ausdrücklich freizugeben. Es wurden
keine Inhalte redigiert.

## Originalnotiz

```text
In android monatswdiget werden punkte bei terminen mit label color jetzt gedoppelt. Das ist nicht richtig
```

Zum Interview wurde ein Screenshot des Android-Monatswidgets bereitgestellt. Die
Originalnotiz, der Wortlaut der Antworten und das bestätigte Sollverhalten sind
im Protokoll unten erhalten.

## Problem und Ziel

Wird für einen Termin im Android-Monatswidget eine individuelle Terminfarbe
gesetzt, erscheinen unter dem jeweiligen Tag derzeit zwei nebeneinanderliegende
Punkte: einer in Kalenderfarbe und ein weiterer in individueller Terminfarbe.
Dadurch wirkt ein einzelner Termin wie zwei Termine.

Ziel ist eine einzige Markierungsposition pro Termin. Beide Farbmerkmale bleiben
dabei erkennbar: Die Kalenderfarbe bildet den äußeren Ring beziehungsweise Rand,
die individuelle Terminfarbe den Mittelpunkt. Termine ohne individuelle
Terminfarbe behalten ihren bisherigen einzelnen Punkt in Kalenderfarbe.

## Nachvollziehen und Ist-/Soll-Verhalten

### Reproduktion

1. Einen Termin mit individueller Terminfarbe im Monatswidget verfügbar machen.
2. Den Termin in einem Tag des Monatsrasters ansehen.
3. Die Markierungen unter der Tageszahl betrachten.

### Ist

Der Termin erzeugt zwei sichtbare Punktobjekte direkt nebeneinander. Das
Datenmodell liefert Kalenderfarbe und individuelle Terminfarbe getrennt, und die
Darstellung rendert beide als eigene Punkte. Die zusätzliche Punktposition erhöht
zudem den visuellen Farbverbrauch im engen Widgetraster.

### Soll

Der Termin erzeugt genau eine kombinierte Markierung:

- Außen: Ring oder Rand in Kalenderfarbe.
- Innen: Mittelpunkt in der individuellen Terminfarbe.
- Ohne individuelle Terminfarbe: unverändert ein einzelner Kalenderfarbpunkt.

Die Markierung wird pro Termin beziehungsweise pro Vorkommen vergeben. Gleiche
Farben werden nicht zusammengefasst. Ein mehrtägiger Termin erhält auf jedem
abgedeckten Tag eine kombinierte Markierung.

## Bestätigtes Konzept

- Der Fehler betrifft nur die Farbpunkte unter den Tagen im Android-Monatswidget.
  Die Terminliste des ausgewählten Tages ist nicht Teil dieses Bugs.
- Jeder Termin erhält genau eine Markierungsposition.
- Bei gesetzter individueller Terminfarbe wird diese Position als Kalenderfarbring
  mit Mittelpunkt in individueller Terminfarbe dargestellt.
- Jeder Termin zählt weiterhin separat; gleichfarbige Termine bleiben mehrere
  Markierungen.
- Höchstens drei Markierungen werden pro Tag dargestellt. `+N` zählt weitere
  Termine, nicht zusätzliche Farbsignale.
- Mehrtägige Termine werden auf jedem abgedeckten Tag wie bestehende
  Ein-Tages-Termine behandelt.
- Transparenz der individuellen Terminfarbe bleibt erhalten. Bei vollständig
  transparenter Mitte bleibt der Kalenderfarbring sichtbar; es gibt keinen
  intransparenten Ersatz.
- Termine ohne individuelle Terminfarbe behalten unverändert ihren einzelnen
  Punkt in Kalenderfarbe.

## Umfang und Ausschlüsse

**Eingeschlossen:**

- Darstellung der täglichen Markierungen im Android-Monatswidget.
- Datenaufbereitung und Rendering der Tageszelle, soweit erforderlich, damit
  Kalender- und individuelle Terminfarbe in einer Markierung kombiniert werden.
- Korrekte Marker- und `+N`-Zählung für mehrere und mehrtägige Termine.
- Transparenz und bestehende Sichtbarkeit der individuellen Terminfarbe.
- Fokussierte Android-Rendering- und Datenprojektionstests.

**Ausgeschlossen:**

- Farbdarstellungen in der Terminliste des ausgewählten Tages.
- Android-Agenda-Widget, andere Android-Kalenderansichten und Web.
- Änderungen an Farbdaten, Farbauswahl, API, Datenbank, Synchronisierung,
  Kalenderzugehörigkeit, Terminzählung oder Berechtigungen.

## Relevante lokale Codebefunde

Stand: lokaler Arbeitsstand. Das Arbeitsverzeichnis enthielt bei diesem Interview
bereits uncommittete Änderungen an `GLOSSARY.md` und eine unversionierte
Issue-Datei; diese wurden nicht geändert.

- [`MonthCalendarWidget.kt`](../../android/app/src/main/kotlin/com/timeleaf/ui/widgets/MonthCalendarWidget.kt):
  Die Tageszellenbildung erzeugt aus jedem Termin sowohl `dotColors` als auch
  `labelDotColors`; die Render-Schleife zeichnet daraus je Termin zwei
  nebeneinanderliegende `ImageView`-Punkte.
- [`widget_month_day_cell.xml`](../../android/app/src/main/res/layout/widget_month_day_cell.xml):
  Das Layout enthält getrennte Views für Kalender- und individuelle Farbmarker.
  Dadurch kann ein Termin aktuell zwei sichtbare Punkte beanspruchen.
- [`MonthWidgetRenderingTest.kt`](../../android/app/src/test/kotlin/com/timeleaf/ui/widgets/MonthWidgetRenderingTest.kt):
  Der bestehende Test erwartet für einen individuell gefärbten Termin aktuell
  explizit einen Kalenderfarbpunkt und einen zusätzlichen Label-Farbpunkt.
- [`MonthWidgetData.kt`](../../android/app/src/main/kotlin/com/timeleaf/ui/widgets/MonthWidgetData.kt):
  Die Widgetprojektion erhält Kalenderfarbe und individuelle Terminfarbe getrennt;
  diese Trennung ist fachlich weiterhin nötig, nur ihre Darstellungsform ist zu
  korrigieren.
- [`event-calendar-color-identification-draft.md`](./event-calendar-color-identification-draft.md):
  Ein vorhandener lokaler Interviewentwurf behandelt die allgemeine Trennung von
  Kalender- und individueller Terminfarbe. Dieses Issue begrenzt die Änderung
  auf die fehlerhafte Doppelpunktdarstellung im Monatswidgetraster und erweitert
  dessen fachlichen Umfang nicht automatisch.

## Begriffe und Glossar

Der aktuelle lokale Entwurf des Glossars unterscheidet die beiden Farbmerkmale:

> **Calendar Color (Kalenderfarbe)**: A color associated with a calendar that
> visually identifies that calendar and its events. An event's individual label
> color does not change this association.
>
> **Event Label Color (Individuelle Terminfarbe)**: An optional color assigned
> to an individual event for visual distinction. It does not change which
> calendar the event belongs to.

Quelle: [`GLOSSARY.md`](../../GLOSSARY.md) im lokalen Workspace. Der
Dokumentstatus ist uncommitted; kein veröffentlichter Repository-Link wird für
diesen Arbeitsstand behauptet.

Kein ADR: Die kombinierte Markierungsdarstellung ist leicht umkehrbar und
begründet keine schwer reversible Architekturentscheidung.

## Abwägungen

- Zwei nebeneinanderliegende Punkte sind nicht geeignet, weil jeder Punkt im
  Tagesraster als Terminposition verstanden wird.
- Ein kompletter Ersatz der Kalenderfarbe durch die individuelle Farbe würde die
  bisher bestätigte Kalenderzuordnung verlieren.
- Ein kombinierter Ring-/Mittelpunkt-Marker erhält beide Bedeutungen, ohne die
  Anzahl der Terminsignale zu erhöhen.
- Das gleiche Grundmuster gilt für transparente individuelle Farben: Der
  Kalenderfarbrand bleibt sichtbar, ohne die Alpha-Semantik der Füllung
  aufzuheben.

## Annahmen und offene Punkte

- **Bestätigt:** Die `+N`-Logik bleibt ereignisbasiert; drei kombinierte Marker
  stehen für höchstens drei Termine.
- **Bestätigt:** Gleiche Farben werden nicht dedupliziert.
- **Technischer Punkt, keine neue Fachfrage:** Die genaue Drawable-, Größen- und
  Alpha-Implementierung sowie eine mögliche Darstellung für ausstehende
  Teilnahme sind in der unabhängigen Entwicklerprüfung festzulegen, solange
  genau eine kombinierte Markierungsposition pro Termin und die bestätigten
  Farbmerkmale erhalten bleiben.

## Verifizierbare Abnahmekriterien

- [ ] Ein individuell gefärbter Termin erzeugt im Monatsraster genau eine
      Markierungsposition, nicht zwei nebeneinanderliegende Punkte.
- [ ] Diese Markierung zeigt die Kalenderfarbe als äußeren Ring oder Rand und
      die individuelle Terminfarbe als Mittelpunkt.
- [ ] Ein Termin ohne individuelle Terminfarbe erzeugt unverändert genau einen
      Punkt in Kalenderfarbe.
- [ ] Mehrere Termine am selben Tag erzeugen je Termin eine Markierung; gleiche
      Farben werden nicht zusammengefasst.
- [ ] Die Begrenzung auf drei Markierungen pro Tag bleibt erhalten; `+N` zählt
      nur weitere Termine und nicht zusätzliche Farbsignale.
- [ ] Ein mehrtägiger Termin erhält pro abgedecktem Tag genau eine Markierung.
- [ ] Teiltransparente und vollständig transparente individuelle Farben behalten
      ihre Alpha-Semantik; bei einer vollständig transparenten Mitte bleibt der
      Kalenderfarbring sichtbar.
- [ ] Die Terminliste des ausgewählten Tages sowie andere Widgets und Ansichten
      ändern ihr Verhalten durch diese Korrektur nicht.
- [ ] Gespeicherte Farben, Kalenderzugehörigkeit, Projektion, Berechtigungen und
      Synchronisierung bleiben unverändert.
- [ ] Die Darstellung bleibt im hellen und dunklen Design lesbar und schneidet
      Ring oder Mittelpunkt im kompakten Tagesraster nicht ab.

## Prüfplan

1. Android-Datenmodell: Test mit Kalenderfarbe plus individueller Terminfarbe,
   Kalenderfarbe allein, mehreren Terminen, gleicher Farbe und mehrtägigem
   Termin. Prüfen, dass jede Tageszelle je Termin genau ein kombiniertes
   Markierungsmodell enthält.
2. Android-Rendering: Den vorhandenen Monatswidgettest anpassen und zusätzlich
   Ring-/Mittelpunkt-Darstellung, Alpha, drei Marker plus `+N`, Hell/Dunkel
   sowie einen Termin ohne individuelle Farbe prüfen.
3. Regression: Die bestehende Terminliste des ausgewählten Tages und deren
   Markierungen mit unverändertem Verhalten gegenprüfen.
4. Geeignete gezielte Suite: `MonthWidgetRenderingTest` und
   `MonthWidgetDataTest`; anschließend die engste vorhandene Gradle-Auswahl für
   beide Testklassen ausführen.
5. In diesem Interview wurden keine Tests oder Implementierungsänderungen
   vorgenommen.

## Vollständiges verfügbares Interviewprotokoll

Die Originalnotiz steht oben. Nachfolgend stehen alle sichtbaren Fragen und
Nutzerantworten in der Reihenfolge und Schreibweise wieder, in der sie im
Interview verfügbar sind. Der Screenshot wurde als visuelle Evidenz betrachtet,
aber nicht als Issue-Anhang vorgesehen. Es sind keine Textlücken bekannt.

<details>
<summary>Interview und Bestätigung des gemeinsamen Verständnisses</summary>

### Nutzer – Originalnotiz

```text
In android monatswdiget werden punkte bei terminen mit label color jetzt gedoppelt. Das ist nicht richtig
```

Ein Screenshot des Android-Monatswidgets war angehängt.

### Assistent – Runde 1

```text
Ich habe den Ist-Zustand bestätigt: Im Monatswidget erzeugt jeder Termin im
Tagesraster derzeit einen Kalenderfarbpunkt und bei gesetzter individueller
Terminfarbe zusätzlich einen zweiten, kleineren Punkt. Das passt zur
angehängten Darstellung. Ich möchte jetzt nur die fachliche Sollregel klären;
es werden dabei noch weder Code noch Glossar noch Issue geändert.
```

Formularfragen:

1. Sollregel im Tagesraster: Wie soll ein einziger Termin mit individueller
   Terminfarbe unter dem Datum dargestellt werden?
   Optionen:
   - Genau ein Punkt pro Termin; bei individueller Terminfarbe ist dieser Punkt
     die individuelle Terminfarbe (Empfehlung für den gemeldeten Fehler)
   - Genau ein Punkt pro Termin; der Punkt bleibt immer in Kalenderfarbe
   - Weiter zwei getrennte Farbsignale, aber ohne sie als zwei
     nebeneinanderliegende Punkte darzustellen
   - Andere Regel
2. Betroffene Widget-Stellen: Wo genau ist die Verdopplung fachlich falsch?
   Optionen: Punkte unter den Tagen im Monatsraster; Farbmarkierungen in der
   Terminliste des ausgewählten Tages; beide Stellen.
3. Mehrere Termine am selben Tag: Wie sollen Termine mit gleicher oder
   verschiedener individueller Terminfarbe gezählt werden?
   Optionen:
   - Jeder Termin erhält weiterhin einen eigenen Punkt; Farben dürfen gleich
     sein
   - Jede angezeigte Farbe nur einmal; gleiche Farben werden zusammengefasst
   - Aktuelle Begrenzung auf höchstens drei Punkte plus `+N` beibehalten; nur
     die Verdopplung pro Termin entfernen
   - Unklar – soll gemeinsam festgelegt werden
4. Erwartetes Verhalten / Abgrenzung: Beschreibe bitte, ob dies nur das
   Monatswidget betrifft oder auch andere Android-Ansichten korrigiert werden
   sollen, und nenne einen typischen Fall mit Erwartung.

### Nutzer – Antwort zu Runde 1

```text
grid_marker_rule=two_distinct_signals
affected_surfaces=day_grid
multiple_events=one_per_event
expected_details=Nur die Punkte im Android-Monatswidget; Termine ohne individuelle Farbe bleiben unverändert.
```

### Assistent – Runde 2

```text
Deine Antwort grenzt den Fehler klar ein: Im Tagesraster soll jeder Termin
genau eine Position erhalten, aber Kalenderfarbe und individuelle Terminfarbe
müssen beide erkennbar bleiben. Die entscheidende offene Frage ist deshalb
nicht die Anzahl der Termine, sondern die visuelle Kombination der zwei Farben
in einem einzigen Marker.
```

Formularfragen:

1. Eine kombinierte Markierung pro Termin: Welche Darstellung entspricht deiner
   Vorstellung?
   Optionen:
   - Kalenderfarbe als äußerer Ring/Rand, individuelle Terminfarbe als gefüllter
     Mittelpunkt (Empfehlung)
   - Kalenderfarbe als Hauptkreis, individuelle Terminfarbe als kleiner Punkt
     darin
   - Ein Kreis mit zwei Hälften in Kalender- und individueller Terminfarbe
   - Andere Darstellung
2. Transparente individuelle Terminfarbe: Wie soll die kombinierte Markierung
   bei vollständig oder teilweise transparenter individueller Terminfarbe
   aussehen?
   Optionen:
   - Alpha der individuellen Farbe beibehalten; der Kalenderfarbring bleibt
     sichtbar
   - Wenn die individuelle Farbe unsichtbar wäre, Mittelpunkt ersatzweise in
     Kalenderfarbe zeigen
   - Nur den Kalenderfarbring zeigen; kein Ersatz durch eine andere Farbe
   - Soll gemäß bestehender Farbregel entschieden werden
3. Zähler und Punktbegrenzung: Soll `+N` weiterhin die Anzahl der Termine
   zählen, die nicht als Marker angezeigt werden?
   Optionen:
   - Ja, höchstens drei kombinierte Marker; `+N` zählt weitere Termine
   - Nein, möglichst alle kombinierten Marker anzeigen
   - Andere Regel

### Nutzer – Antwort zu Runde 2

```text
combined_marker=calendar_ring_label_center
transparent_label=preserve_alpha_calendar_ring
count_badge=event_count_after_three
```

### Assistent – Bestätigungsvorlage

```text
Gemeinsames Verständnis – bitte prüfen:

Aus der Originalnotiz und dem Screenshot sowie deinen Antworten halte ich fest:

- Der Fehler betrifft ausschließlich die Farbpunkte unter Tagen im
  Android-Monatswidget. Die Terminliste des ausgewählten Tages ist nicht Teil
  dieses Bugs.
- Ist: Bei einem Termin mit individueller Terminfarbe erscheinen aktuell zwei
  nebeneinanderliegende Punkte – Kalenderfarbe und individuelle Terminfarbe –
  und lassen ihn wie zwei Termine wirken.
- Soll: Jeder Termin belegt genau eine Punktposition. Bei gesetzter individueller
  Terminfarbe wird daraus eine kombinierte Markierung: Kalenderfarbe außen als
  Ring/Rand und individuelle Terminfarbe als Mittelpunkt.
- Jeder Termin erhält weiterhin seine eigene kombinierte Markierung; gleiche
  Farben werden nicht zusammengefasst. Mehrtägige Termine behalten pro
  abgedecktem Tag eine Markierung.
- Es bleiben höchstens drei Terminsignale pro Tag sichtbar; `+N` zählt weitere
  Termine, nicht Farbsignale.
- Termine ohne individuelle Farbe behalten die bisherige Darstellung mit
  Kalenderfarbpunkt unverändert.
- Transparenz der individuellen Farbe bleibt erhalten; bei einer vollständig
  transparenten Mitte bleibt der Kalenderfarbrand sichtbar. Es gibt keinen
  intransparenten Ersatz.

Abgrenzung: keine Änderung an Agenda-Widget, Android-Kalenderansichten, Web,
Farbdaten, Terminzählung oder Berechtigungen.

Ist dieses gemeinsame Verständnis vollständig und korrekt? Bei „Nein“ kannst du
die Abweichungen als freien Text ergänzen.
```

### Nutzer – Bestätigung

```text
confirmed=true
corrections=
```

</details>
