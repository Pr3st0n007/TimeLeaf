# Android: Kommentare in der Terminansicht kompakter darstellen

## Originalnotiz

> Kommentar, zeitpunkt und reaktion nimmt eine menge platz ein

Zur Notiz wurde ein Screenshot der Android-Terminansicht bereitgestellt. Er zeigt
Eigene Kommentare mit Sprechblase, Zeitstempel, Bearbeiten/Löschen-Menü, Avatar
und Reaktionszeile sowie die fixe Eingabezeile. Das Bild ist nur im ursprünglichen
Gespräch verfügbar und diesem Entwurf nicht beigefügt. Für eine spätere visuelle
Prüfung muss es erneut bereitgestellt oder nach Freigabe separat veröffentlicht
werden.

## Problem und Ziel

In der aktuellen Android-Terminansicht beansprucht jeder Kommentar drei vertikale
Bausteine: die Sprechblase, eine Zeile für Zeitstempel und Bearbeitet-Markierung
sowie gegebenenfalls das Aktionenmenü, und darunter eine eigene Reaktionszeile.
Zusätzlich werden 16 dp Listenabstand pro Kommentar verwendet.

Ziel ist eine deutlich kompaktere Darstellung, ohne Kommentarinhalt, Zeitangabe,
Reaktionen, Avatar, Bearbeitungs-/Löschaktionen, Berechtigungen oder
Bedienbarkeit zu verlieren.

### Aktuelles und erwartetes Verhalten

- **Aktuell:** Kommentar, Zeitstempel/Aktionen und Reaktionen stehen in getrennten
  vertikalen Zeilen. Bei eigenen Kommentaren nimmt das 48-dp-Aktionenmenü in der
  Zeitzeile zusätzlichen Platz ein.
- **Erwartet:** Kommentartext und Metadaten bilden einen gemeinsamen kompakten
  Block. Unter der Sprechblase erscheint höchstens eine Bedienzeile mit
  Reaktionen, Reaktion-hinzufügen-Symbol und gegebenenfalls Aktionen. Lange
  Reaktionsreihen scrollen horizontal.

## Bestätigtes Konzept

- Ausschließlich Kommentare in der Android-Terminansicht werden umgestellt.
  Weboberfläche, Aufgabenkommentare, Kalendernotizen, Backend und Datenverträge
  bleiben unverändert. [Q1/A1, Q11/A11]
- Kommentartext, genauer Zeitstempel und gegebenenfalls die Markierung
  „bearbeitet“ stehen im selben Sprechblasenblock. Der Zeitstempel erscheint
  klein und rechts unten unter dem Text. Heute wird weiterhin die Uhrzeit, an
  anderen Tagen Datum und Uhrzeit angezeigt. [Q2/A2, Q4/A4, Q6/A6]
- Direkt unter der Sprechblase gibt es höchstens eine gemeinsame Bedienzeile.
  Sie enthält vorhandene Reaktions-Chips, das Symbol zum Hinzufügen einer
  Reaktion und bei eigenen Kommentaren das Bearbeiten-/Löschen-Menü. [Q3/A3,
  Q7/A7]
- Die Bedienzeile bleibt bei vielen Reaktionen horizontal scrollbar und bricht
  nicht in mehrere Zeilen um. [Q8/A8]
- Avatar beziehungsweise Initiale, Autorenzuordnung und bestehende Berechtigungen
  bleiben erhalten. Alle Aktionen bleiben direkt verfügbar. [Q5/A5]
- Kommentare werden nicht gekürzt. Platz wird durch kompaktere Struktur und
  kleinere Abstände gespart, nicht durch Verbergen von Inhalt. [Q3/A3, Q9/A9]
- Vertikale Abstände zwischen Kommentaren werden reduziert. Interaktive Ziele
  bleiben mindestens 48 dp groß; Screenreader-Beschriftungen werden beibehalten.
  Schmale Breiten, lange Texte, vergrößerte Schrift sowie helles und dunkles
  Design müssen ohne Überlappung oder Abschneiden funktionieren. [Q10/A10]

## Umfang und Ausschlüsse

Nur die Darstellung von Kommentaren in der Android-Terminansicht einschließlich
ihrer Kommentarreaktionen und Besitzeraktionen wird geändert.

Nicht Teil des Umfangs:

- Weboberfläche oder andere Plattformen;
- Aufgabenkommentare oder Kalendernotizen;
- Backend, API-Datenverträge oder Persistenz;
- Sichtbarkeit, Berechtigungen oder Zuständigkeit für Kommentare;
- Reaktionslogik, Reaktionsauswahl, Personenliste oder Reaktionszähler;
- Kürzen langer Kommentare oder Einführen von „Mehr anzeigen“.

Keine Umsetzung wurde beauftragt. Die Bestätigung des Konzepts ist weder
Veröffentlichungs- noch Implementierungs- oder Abschlussfreigabe.

## Lokale Codebefunde

Stand: lokaler Arbeitsstand untersucht; nicht als gegen den veröffentlichten
Hauptbranch verifiziert auszugeben.

- `android/app/src/main/kotlin/com/timeleaf/ui/event/EventDetailScreen.kt`:
  `CommentRow` trennt Sprechblase, eine Zeit-/Bearbeitet-/Menüzeile und
  `reactionContent`.
- Dieselbe Datei: `CommentRow` begrenzt den Kommentarblock auf 280 dp. Das
  Besitzer-Aktionsmenü verwendet einen 48-dp-`IconButton`.
- Dieselbe Datei: Die Kommentarreaktionen werden durch `ReactionsBar` dargestellt.
  Reaktions-Chips und das Hinzufügen-Ziel haben mindestens 48 dp Höhe; die
  Reaktionsleiste ist horizontal scrollbar.
- Dieselbe Datei: Die übergeordnete `LazyColumn` verwendet 16 dp Abstand zwischen
  den Einträgen. `CommentInputBar` bleibt als fixe untere Eingabeleiste bestehen.
- `formatTimestamp` zeigt heute `HH:mm`, sonst `dd.MM. HH:mm`; dieser vorhandene
  Inhalt soll erhalten bleiben.
- `android/app/src/test/kotlin/com/timeleaf/ui/design/DesignRenderingTest.kt`:
  Bestehende Compose-/Darstellungstests prüfen Termin- und Kommentarreaktionen,
  Ausrichtung, 48-dp-Ziele sowie den Screenshot der Diskussionsansicht.
- Im Arbeitsverzeichnis bestehen bereits Änderungen an anderen Dateien. Dazu
  gehören `GLOSSARY.md` und mehrere Issue-Entwürfe. Sie sind von diesem Entwurf
  nicht verändert oder erweitert worden.

## Abwägungen und offene Punkte

- Zeit und Bearbeitet-Markierung in die Sprechblase zu verlagern beseitigt eine
  eigene nicht-interaktive Zeile, ohne Informationen zu verlieren.
- Reaktionen und Besitzeraktionen in einer einzigen Bedienzeile bündeln die
  interaktiven Elemente. Die visuelle Aktionsfläche kann kleiner aussehen, die
  eigentliche Tippfläche bleibt mindestens 48 dp groß.
- Horizontales Scrollen bei vielen Reaktionen verhindert zusätzlichen
  vertikalen Platzbedarf. Ein Kommentar mit sehr langem Text darf weiterhin
  höher werden.
- Die genaue Padding- und Typografieabstimmung ist ein Implementierungsdetail.
  Sie muss das bestätigte Ziel — kompakter Kommentarblock mit einer
  Bedienzeile — erfüllen.
- Die ursprüngliche Screenshot-Datei ist nicht Teil dieses lokalen Entwurfs.
  Vor Veröffentlichung ist zu entscheiden, ob überhaupt ein Screenshot
  benötigt wird und ob sichtbare Initialen beziehungsweise Namen akzeptabel
  sind.
- Es bleiben keine offenen Produktentscheidungen aus dem Interview.
- Ein ADR ist nicht erforderlich, da es sich um eine leicht rückgängig zu
  machende UI-Änderung ohne Architektur- oder Datenkompromiss handelt.

## Verifizierbare Abnahmekriterien

- [ ] Nur Kommentare der Android-Terminansicht sind betroffen; Web, Aufgaben,
  Kalendernotizen, Backend und Datenverträge bleiben unverändert. [Q1/A1,
  Q11/A11]
- [ ] Kommentartext, genauer Zeitstempel und gegebenenfalls „bearbeitet“
  erscheinen gemeinsam in einem kompakten Sprechblasenblock. [Q2/A2, Q4/A4,
  Q6/A6]
- [ ] Unter der Sprechblase gibt es höchstens eine Bedienzeile mit vorhandenen
  Reaktionen, Hinzufügen-Symbol und gegebenenfalls Besitzer-Aktionsmenü.
  [Q3/A3, Q7/A7]
- [ ] Viele Reaktionen bleiben in dieser Zeile horizontal scrollend
  erreichbar und erzeugen keine zweite Zeile. [Q8/A8]
- [ ] Kurze und lange Kommentartexte bleiben vollständig lesbar; es gibt kein
  Ellipsis und kein „Mehr anzeigen“. [Q9/A9]
- [ ] Avatar/Initiale, Zeitformat, Bearbeitet-Markierung, Bearbeiten/Löschen,
  Reaktionsauswahl, Zähler, Entfernen eigener Reaktionen, Personenansicht und
  Berechtigungen funktionieren unverändert. [Q3/A3, Q5/A5]
- [ ] Vertikale Abstände zwischen Kommentaren sind gegenüber dem aktuellen
  Layout sichtbar reduziert. [Q10/A10, Q11/A11]
- [ ] Bei 360/480 dp Breite, vergrößerter Schrift, langen Kommentaren und
  vielen Reaktionen sowie in hellem und dunklem Design treten keine
  Überlappungen oder Abschneidungen auf. [Q10/A10]
- [ ] Interaktive Bedienflächen bleiben mindestens 48 dp groß und besitzen
  verständliche lokalisierte Screenreader-Beschriftungen. [Q10/A10]
- [ ] Die fixe Nachrichteneingabe bleibt erhalten; sie verdeckt oder überschneidet
  die letzte Reaktionszeile auch mit geöffneter Tastatur nicht. [Q11/A11]

## Prüfplan

1. `DesignRenderingTest` für kurze und lange eigene beziehungsweise fremde
   Kommentare ergänzen. Sichtbare Metadaten und vollständigen Text prüfen.
2. Prüfen, dass Zeitstempel und „bearbeitet“ in der Sprechblase liegen und die
   Reaktionen sowie gegebenenfalls das Besitzer-Aktionsmenü dieselbe
   Bedienzeile teilen.
3. Reaktionsleiste mit mehreren Reaktionen rendern und horizontales Scrollen
   statt vertikalem Umbruch prüfen.
4. Vorhandene Reaktionsinteraktionen, Bearbeiten, Löschen und
   Reaktionsauswahl unverändert testen.
5. Bestehende Darstellungsmatrix für 360/480 dp, Hell/Dunkel und vergrößerte
   Schrift verwenden. Zusätzlich lange Kommentare und mehrere Reaktionen
   kombinieren.
6. 48-dp-Tippflächen und Screenreader-Beschriftungen prüfen.
7. Betroffene Android-Compose-Tests und Kotlin-Kompilierung ausführen.
8. Soweit ein Gerät oder Emulator verfügbar ist, die fixe Eingabezeile mit
   geöffneter Tastatur und TalkBack prüfen. Nicht ausgeführte Geräteprüfungen
   ausdrücklich als unbestätigt berichten.

## Begriffe und Dokumentationsstand

Der vorhandene Glossarbegriff **Reaction (Reaktion)** passt weiterhin:

> An emoji signal that a person adds to an event or comment. The person can
> remove their own reaction, and multiple people may use the same emoji.

Quelle: `GLOSSARY.md`, lokaler Arbeitsstand. Kein neuer Begriff ist erforderlich;
bestehende lokale Änderungen am Glossar wurden nicht verändert. Ein ADR ist
nicht erforderlich.

## Veröffentlichung

Vorgeschlagenes Ziel: privates Repository `Pr3st0n007/TimeLeaf`. Der
Entwurf enthält keine Namen aus dem Screenshot, übernimmt nur dessen Inhalte
und die wörtliche Nutzerantwort „1–5 ja“ beziehungsweise „6–10 ja“. Der
Screenshot selbst wird nicht veröffentlicht.

Es sind keine zusätzlichen Issue-Kommentare geplant; das vollständige Interview
passt in den Issue-Body. Veröffentlichung erfolgt nur nach ausdrücklicher
Freigabe dieses Entwurfs und des Zielrepositories. Eine Veröffentlichung ist
weder Implementierungs- noch Abschlussfreigabe.

## Vollständiges verfügbares Interviewprotokoll

Die sichtbaren Fragen, Empfehlungen und Antworten sind nachstehend vollständig
und in Reihenfolge wiedergegeben. Der Nutzer antwortete in den strukturierten
Feldern. Die Originalnotiz steht oben.

<details>
<summary>Interview: Q1–Q11 und Verständigungsbestätigung</summary>

### Assistent: Runde 1

Ich habe die Originalnotiz und den Screenshot geprüft. Aktuell wird jeder
Kommentar in einer Sprechblase angezeigt; darunter stehen Zeitpunkt/Bearbeitet
und bei eigenen Kommentaren ein 48-dp-Menübutton, danach folgt eine eigene
48-dp-Reaktionszeile. Der Listenabstand beträgt zusätzlich 16 dp.

❓ **Q1 – Umfang:** Soll diese Änderung ausschließlich die Android-Terminansicht
und deren Kommentare kompakter gestalten, während Web, Kalendernotizen,
Aufgabenkommentare, Backend und Datenmodell unverändert bleiben?

➡️ Meine Empfehlung: Ja, damit das Issue eng und verifizierbar bleibt.

❓ **Q2 – Zielbild:** Sollen Kommentartext und Zeitpunkt in einen kompakten
Kommentarblock zusammengeführt werden und Zeitstempel, Bearbeitet-Markierung,
Reaktions-Chips und Menü in höchstens einer gemeinsamen, direkt angrenzenden
Zeile statt in getrennten vertikalen Zeilen erscheinen?

➡️ Meine Empfehlung: Ja. So bleibt jede Information und Bedienung verfügbar,
ohne den 48-dp-Mindestzielbereich für interaktive Elemente zu unterschreiten.

❓ **Q3 – Reaktionsdarstellung:** Soll die Reaktionsfunktion weiterhin direkt
sichtbar bleiben, also vorhandene Emoji/Anzahlen plus ein Symbol zum
Hinzufügen, statt hinter einer weiteren Aktion verborgen zu werden?

➡️ Meine Empfehlung: Ja. Das spart Platz durch Anordnung, nicht durch
Verstecken vorhandener Funktionen.

❓ **Q4 – Metadaten:** Soll der genaue Zeitstempel weiterhin immer sichtbar sein
(heute Uhrzeit, sonst Datum + Uhrzeit), und soll „bearbeitet“ daneben erhalten
bleiben?

➡️ Meine Empfehlung: Ja. Beide Angaben sind nützlich und können klein
typografiert werden.

❓ **Q5 – Identität und Besitzeraktionen:** Soll die vorhandene Darstellung mit
Avatar/Initiale sowie das Bearbeiten-/Löschen-Menü für eigene Kommentare
erhalten bleiben, nur kompakter angeordnet werden?

➡️ Meine Empfehlung: Ja. Autorenzuordnung und bestehende Berechtigungen sollen
nicht verändert werden.

Bitte antworte zu allen fünf Punkten, am einfachsten mit „1–5 ja“, und nenne
anschließend Abweichungen.

### Nutzer: A1

> 1–5 ja

### Assistent: Runde 2

Q1–Q5 sind bestätigt: „1–5 ja“. Darauf aufbauend ist nur noch die konkrete
kompakte Anordnung und ihre Abnahme offen.

❓ **Q6 – Zeit im Kommentarblock:** Soll der Zeitstempel (und ggf. „bearbeitet“)
rechts unten in der Sprechblase stehen, klein und mit Abstand unter dem
Kommentartext, statt als eigene Zeile darunter?

➡️ Meine Empfehlung: Ja. Auch kurze Kommentare wie „test“ bleiben dadurch als
ein kompakter Block lesbar.

❓ **Q7 – Aktionen und Reaktionen:** Sollen vorhandene Reaktions-Chips,
Reaktion-hinzufügen-Symbol und bei eigenen Kommentaren das
Bearbeiten/Löschen-Menü in genau einer gemeinsamen Bedienzeile direkt unter
der Sprechblase angeordnet werden?

➡️ Meine Empfehlung: Ja. Es gibt keine zweite separate Zeile mehr;
nicht-interaktive Zeitinformationen sind bereits in der Sprechblase.

❓ **Q8 – Viele Reaktionen:** Soll diese gemeinsame Bedienzeile bei vielen
Emoji horizontal scrollbar bleiben, statt in mehrere Zeilen umzubrechen?

➡️ Meine Empfehlung: Ja. Damit ein Kommentar mit vielen Reaktionen nicht wieder
vertikal viel Platz belegt; alle Reaktionen bleiben erreichbar.

❓ **Q9 – Lange Kommentare:** Soll der vollständige Kommentartext weiterhin
angezeigt und nicht gekürzt werden, auch wenn die Sprechblase dadurch höher
wird?

➡️ Meine Empfehlung: Ja. Gespart wird bei redundanten Zeilen und Abständen,
nicht durch Informationsverlust oder ein „Mehr anzeigen“.

❓ **Q10 – Abstände und Barrierefreiheit:** Soll zusätzlich festgehalten werden,
dass die Abstände zwischen Kommentaren sichtbar kleiner werden, während
Bedienflächen mindestens 48 dp bleiben und bei 360/480 dp Breite, langer
Schrift, großer Schrift sowie Hell-/Dunkelmodus keine Überlappungen oder
Abschneidungen entstehen?

➡️ Meine Empfehlung: Ja. Screenreader-Beschriftungen und bestehende Aktionen
bleiben erhalten und werden explizit abgenommen.

Bitte antworte zu Q6–Q10, am einfachsten mit „6–10 ja“, und nenne
Abweichungen.

### Nutzer: A2

> 6–10 ja

### Assistent: Verständigungsbestätigung

Gemeinsames Verständnis zur Bestätigung:

- Betroffen sind ausschließlich Kommentare in der Android-Terminansicht; Web,
  Aufgaben, Kalendernotizen, Backend und Datenverträge bleiben unverändert.
- In jeder Sprechblase stehen Kommentartext sowie klein darunter rechts der
  genaue Zeitstempel und gegebenenfalls „bearbeitet“.
- Direkt unter der Sprechblase folgt höchstens eine gemeinsame Bedienzeile mit
  vorhandenen Reaktionen, Symbol zum Hinzufügen und – bei eigenen Kommentaren –
  Bearbeiten/Löschen-Menü.
- Bei vielen Reaktionen scrollt diese Zeile horizontal statt umzubrechen.
- Kommentare werden nicht gekürzt; Avatar, Berechtigungen, Aktionen, Inhalte und
  Reaktionsverhalten bleiben erhalten.
- Vertikale Abstände werden reduziert; mindestens 48-dp-Bedienflächen,
  Screenreader-Beschriftungen sowie 360/480-dp-, lange-Schrift-, Hell/Dunkel-
  und große-Schrift-Abnahme bleiben verbindlich.
- Das Interview ist abgeschlossen; eine Issue-Veröffentlichung oder
  Implementierung ist damit noch nicht freigegeben.

❓ **Q11 – Gemeinsames Verständnis:** Ist diese Zusammenfassung vollständig und
korrekt?

➡️ Meine Empfehlung: Ja, danach dokumentiere ich den Issue-Entwurf in einer
späteren, separat freizugebenden Phase.

### Nutzer: A11

> ja

</details>
