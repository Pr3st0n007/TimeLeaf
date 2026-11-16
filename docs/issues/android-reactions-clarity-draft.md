# Android: Reaktions-Chips vereinheitlichen und Personenansicht verbessern

## Originalnotiz

> Beim reagieren flackert es kurz an der reaktion, als wenn kurz ein menü aufgehen würde. Außerdem finde ich es verwirrend, dass man links und rechts klicken kann. Man soll nur durch einen langen klick sehen könen, wer wie reagiert hat. Außerdem ist das ansichtsmenü wer wie reagiert hat häßlich

Zur Notiz wurden zwei Screenshots der Android-Terminansicht bereitgestellt. Sie zeigen den Reaktionsbereich und die derzeitige Personenansicht. Die Screenshots sind diesem Entwurf nicht beigefügt; sie enthalten sichtbare Teilnehmernamen.

## Problem und Ziel

Beim Reagieren wird laut Nutzer kurz ein Flackern mit Menü-Anmutung sichtbar. Außerdem gibt es zwei normale Tippbereiche auf einem Reaktions-Chip: Das Emoji schaltet die eigene Reaktion um, die Anzahl öffnet die Personenliste. Diese unterschiedliche Bedienung ist verwirrend. Die Personenliste wird als unpassend gestalteter Dialog wahrgenommen.

Ziel ist eine einheitliche und vorhersehbare Bedienung sowie eine besser passende Personenansicht, ohne die Reaktionsfunktion oder ihre Berechtigungen zu ändern.

### Reproduktion und Verhalten

- **Berichtete Aktion:** Beim Reagieren auf einen Chip flackert kurz etwas an der Reaktion, als würde ein Menü geöffnet.
- **Ist:** Der Nutzer kann das Flackern derzeit nicht genauer beschreiben oder erneut auslösen. Der genaue Chipbereich, der Kontext (Termin oder Kommentar), der Zeitpunkt und die technische Ursache sind unbekannt. Die Ursache wird nicht aus dem Symptom abgeleitet.
- **Soll:** Ein normaler Tipp auf den Chip schaltet die eigene Reaktion unmittelbar um. Dabei öffnet sich keine Personenansicht oder ein Menü. Die Personenliste ist nur über langen Druck erreichbar (zusätzlich über eine separate Screenreader-Aktion).

## Bestätigtes Konzept

- Ein normaler Tipp an beliebiger Stelle eines Reaktions-Chips fügt die eigene Reaktion hinzu oder entfernt sie; Anzahl und ausgewählter Zustand bleiben sichtbar. [Q3/A3, Q6/A6]
- Ein langer Druck auf den Chip öffnet die Personenliste für genau dieses Emoji. Ein normaler Tipp auf die Anzahl öffnet die Personenliste nicht mehr. [Q3/A3]
- Eine beschriftete Barrierefreiheitsaktion ermöglicht Screenreadern, die Personenliste ohne langen Druck zu öffnen. [Q3/A3]
- Das Verhalten gilt in der Android-Terminansicht sowohl für Terminreaktionen als auch für Kommentarreaktionen. [Q2/A2]
- Die Personenansicht wird vom bisherigen `AlertDialog` in ein Material-3-Bottom-Sheet geändert: Emoji und „Reaktionen“ als Kopf, gut gegliederte Namenszeilen sowie die vorhandenen Lade-, Leer-, Fehler/Wiederholen- und Mehr-laden-Zustände bleiben erhalten. Die API liefert Namen, keine Profilbilder. [Q4/A4]
- Die eigene Reaktion wird weiterhin unmittelbar aktualisiert. Bestehende Fehler- und Rücksetzlogik bleibt erhalten. Der unerwünschte kurze Menüeffekt soll nicht auftreten. [Q6/A6]
- Der gemeldete Flacker-Effekt ist derzeit nicht genauer reproduzierbar; der Entwurf behauptet keine technische Ursache. [Q1/A1, Q5/A5]

## Umfang und Ausschlüsse

Nur die Android-Terminansicht, einschließlich Reaktionen auf Termine und Kommentare. Web, Backend, Datenverträge und sonstige Reaktionsregeln bleiben unverändert. [Q2/A2, Q3/A3]

Keine Änderung daran, dass ein Nutzer eigene Reaktionen hinzufügt oder entfernt, an der Anzahl, den Sichtbarkeitsregeln oder daran, welche Personen für eine Reaktion angezeigt werden. Die Reaktionsauswahl zum Hinzufügen bleibt unverändert.

Keine Umsetzung wurde beauftragt. Die Bestätigung dieses Entwurfs ist weder Veröffentlichungs-, Implementierungs- noch Abschlussfreigabe.

## Lokale Codebefunde

Stand: lokaler Arbeitsstand untersucht; nicht als gegen den veröffentlichten Hauptbranch verifiziert auszugeben.

- `android/app/src/main/kotlin/com/timeleaf/ui/event/EventDetailScreen.kt`: `ReactionsBar` wird sowohl für Terminreaktionen als auch für Kommentarreaktionen verwendet.
- In derselben Datei hat der Emoji-Bereich des Chips derzeit `onToggle`; der getrennte Zählerbereich öffnet die Personenliste sowohl bei normalem Tipp als auch bei langem Druck. Der Emoji-Bereich unterstützt ebenfalls langen Druck.
- Dieselbe Datei stellt `reactionPeople` als `AlertDialog` mit Emoji-Titel, Namensliste, Ladeindikator, Leerzustand, Fehler/Wiederholen und „Weitere laden“ dar.
- `android/app/src/main/kotlin/com/timeleaf/ui/event/EventDetailViewModel.kt` lädt die Personenliste sowohl für Termin- als auch für Kommentarreaktionen und unterstützt weitere Seiten.
- `android/app/src/main/kotlin/com/timeleaf/data/repository/ReactionsRepository.kt`: Terminreaktionen werden zunächst optimistisch aktualisiert und anschließend durch die Serverantwort ersetzt oder bei Fehler zurückgesetzt. Das ist ein relevantes bestehendes Verhalten, aber keine bestätigte Erklärung für das gemeldete Flackern. Kommentarreaktionen haben einen eigenen Ladezustand.
- `android/app/src/main/kotlin/com/timeleaf/data/network/ApiClient.kt`: `ReactionPersonDto` enthält ID und Anzeigenamen, aber keine Profilbilddaten.
- `android/app/src/test/kotlin/com/timeleaf/ui/design/DesignRenderingTest.kt`: Bestehende Tests prüfen derzeit sowohl den Tipp auf das Emoji als auch den separaten Tipp auf die Anzahl sowie langen Druck. Sie müssen die bestätigte Gestenänderung abdecken.
- `GLOSSARY.md` enthält den ergänzten Begriff „Reaction (Reaktion)“. Die Datei enthält bereits andere unversionierte Änderungen; diese müssen bei jeder weiteren Bearbeitung erhalten bleiben.

## Abwägungen und offene Punkte

- Der bisherige separate Tippbereich auf der Anzahl wird entfernt. Ein einzelner Chip-Tipp ist dadurch konsistent, während langer Druck und Screenreader-Aktion den Zugriff auf die Personenliste erhalten.
- Ein Bottom-Sheet passt besser zur mobilen, scrollbaren Personenliste als der derzeitige Dialog. Die bestehenden Lade-, Leer-, Fehler- und Pagination-Zustände bleiben erhalten.
- Es gibt keine offenen Produktentscheidungen. Die genaue Reproduktion und Ursache des Flackerns sind weiterhin unbekannt und müssen bei einer Umsetzung als unbestätigt behandelt werden.
- Ein ADR ist nicht erforderlich: Es handelt sich um eine leicht rückgängig zu machende UI-Änderung ohne langfristig bindende Architekturentscheidung.

## Verifizierbare Abnahmekriterien

- [ ] Ein normaler Tipp auf Emoji **oder Anzahl** eines Reaktions-Chips schaltet ausschließlich die eigene Reaktion um; kein Teil des normalen Tippbereichs öffnet die Personenliste. [Q3/A3]
- [ ] Langer Druck auf den Chip öffnet die Personenliste für das zugehörige Emoji, sowohl bei Termin- als auch bei Kommentarreaktionen. [Q2/A2, Q3/A3]
- [ ] Die Personenliste lässt sich zusätzlich über eine verständlich beschriftete Screenreader-Aktion öffnen. [Q3/A3]
- [ ] Die Personenliste erscheint als Material-3-Bottom-Sheet mit Emoji-/Reaktionstitel und gut lesbaren Namenszeilen. Profilbilder werden nicht vorausgesetzt. [Q4/A4]
- [ ] Ladezustand, leerer Zustand, Fehler mit Wiederholen und Laden weiterer Personen funktionieren im Bottom-Sheet weiterhin. [Q4/A4]
- [ ] Die Reaktions-Chips aktualisieren die eigene Auswahl unmittelbar. Ein fehlgeschlagener Speichervorgang erhält das bestehende Fehler-/Rücksetzverhalten. Ein normaler Tipp öffnet keine kurzzeitige Personenansicht oder ein Menü. [Q6/A6]
- [ ] Der Reaktionseinstieg, die Emoji-Auswahl, Anzahl, eigene Reaktionen, Berechtigungen und Sichtbarkeitsregeln bleiben unverändert.
- [ ] Geänderte Interaktionen und das Bottom-Sheet sind in den bestehenden Android-Design-/Compose-Tests abgedeckt; die Darstellung bleibt bei schmalen Breiten, vergrößerter Schrift sowie hellem und dunklem Design nutzbar.
- [ ] Die gemeldete Flacker-Ursache wird nicht als behoben oder diagnostiziert ausgegeben, solange sie nicht reproduziert und verifiziert werden kann. [Q1/A1, Q5/A5]
- [ ] Web, Backend und sonstige Plattformen bleiben unverändert. [Q2/A2, Q3/A3]

## Prüfplan

1. `DesignRenderingTest` gezielt aktualisieren: normaler Tipp auf Emoji und Anzahl toggelt jeweils; weder öffnet Personen. Langer Druck auf beide sichtbaren Chipbereiche öffnet Personen für das richtige Emoji.
2. Dieselben Interaktionen für Termin- und Kommentarreaktionen prüfen.
3. Screenreader-Aktion und zugängliche Bezeichnung prüfen.
4. Bottom-Sheet mit Namen, Ladezustand, leerem Zustand, Fehler/Wiederholen und weiterer Seite rendern und bedienen.
5. Bestehende Darstellungsmatrix für Breite, Schriftgröße und helles/dunkles Design verwenden; prüfen, dass Chip und Personenliste nicht abgeschnitten oder überlagert werden.
6. Die betroffenen Android-Unit-/Compose-Tests und Kotlin-Kompilierung ausführen. Ein Gerätelauf zur Flacker-Reproduktion ist derzeit nicht planbar, weil der Effekt nicht erneut ausgelöst werden kann; wenn er später reproduziert wird, konkrete Schritte und Gerätedaten ergänzen.

## Begriffe: Glossar-Snapshot

Quelle: `GLOSSARY.md`, lokaler, nicht versionierter Arbeitsstand. Zum Veröffentlichungszeitpunkt wurde kein veröffentlichter Repository-Link verifiziert.

> **Reaction (Reaktion)**:
> An emoji signal that a person adds to an event or comment. The person can remove their own reaction, and multiple people may use the same emoji.

## Vollständiges verfügbares Interviewprotokoll

Die sichtbaren Fragen und Antworten sind nachstehend vollständig und in Reihenfolge wiedergegeben. Der Nutzer antwortete über die jeweiligen strukturierten Felder; die Feldnamen sind zur eindeutigen Zuordnung ergänzt. Die ursprüngliche Notiz steht oben.

<details>
<summary>Interview: Q1–Q7 und Verständigungsbestätigung</summary>

### Assistent: Runde 1

Ich habe die Android-Implementierung und die beiden Screenshots geprüft. Im Reaktions-Chip sind derzeit zwei getrennte Klickbereiche eingebaut: Tippen auf das Emoji schaltet die Reaktion um, Tippen auf die Anzahl öffnet die Personenliste; ein langer Druck öffnet sie ebenfalls. Die Personenliste wird momentan als `AlertDialog` dargestellt. Reaktionen werden zunächst optimistisch aktualisiert und anschließend durch die Serverantwort ersetzt; aus dem Code allein lässt sich daher nicht erkennen, wodurch das von dir beobachtete kurze Flackern ausgelöst wird.

## Runde 1 – offene Fragen

❓ **Q1 – Flackern reproduzieren**: Was genau flackert kurz: die Farbe/Markierung des Chips oder ein Menü bzw. die Personenansicht? Bei welcher Aktion tritt es auf (einmal tippen auf Emoji, Anzahl oder langer Druck), bei Termin- oder Kommentarreaktionen, und unmittelbar oder erst nach kurzer Verzögerung? Falls unklar, reicht auch „noch nicht genauer eingegrenzt“.

---

❓ **Q2 – Umfang**: Soll die Änderung nur die Reaktionen am Termin betreffen oder auch die Reaktionen auf Kommentare? Der Android-Code verwendet dafür denselben Reaktionsbaustein.

➡️ **Meine Empfehlung**: beide Stellen in der Android-Terminansicht einheitlich ändern; Web und andere Plattformen bleiben außen vor.

---

❓ **Q3 – Gesten**: Soll ein normaler einzelner Tipp auf irgendeinen Teil eines Reaktions-Chips die eigene Reaktion hinzufügen/entfernen, während ausschließlich ein langer Druck auf den Chip die Personenliste öffnet? Für Screenreader könnte zusätzlich eine explizite Barrierefreiheitsaktion „Reagierende Personen anzeigen“ angeboten werden, ohne einen normalen zweiten Tippbereich einzuführen.

➡️ **Meine Empfehlung**: ja; ein Tipp überall schaltet um, langer Druck zeigt die Personen, und eine separate Screenreader-Aktion erhält die Zugänglichkeit.

---

❓ **Q4 – Personenansicht**: Soll der derzeitige Dialog durch ein Material-3-Bottom-Sheet ersetzt werden? Vorschlag: kompakter Kopf mit Emoji und „Reaktionen“, klar gegliederte Namenszeilen sowie weiterhin Lade-, Leer-, Fehler/Wiederholen- und „Weitere laden“-Zustände. Die vorhandene API liefert Namen, aber keine Profilbilder.

➡️ **Meine Empfehlung**: ja, Bottom-Sheet mit Namenszeilen und den bestehenden Lade-/Fehler-/Pagination-Funktionen.

### Nutzer: A1 zu Q1–Q4

- Q1: „kann ich nicht“
- Q2: „Beide: Termin- und Kommentarreaktionen in Android“
- Q3: „deine empfehlung“
- Q4: „deine empfehlung“

### Assistent: Runde 2

Danke. Ich nehme mit: Beide Stellen (Termin und Kommentare), der Tipp-/Langdruck-Ablauf und ein Material-3-Bottom-Sheet sind bestätigt. Damit sind noch drei Punkte offen, bevor ich das Verständnis dokumentiere:

❓ **Q5 – Beobachtungslücke**: Bedeutet „kann ich nicht“, dass du das Flackern momentan nicht genauer beschreiben oder erneut auslösen kannst? Dann halte ich nur deine ursprüngliche Beobachtung fest und kennzeichne Reproduktionsschritte sowie technische Ursache ausdrücklich als unbekannt.

➡️ **Meine Empfehlung**: Ja, als derzeit nicht genauer reproduzierbar dokumentieren; keine Ursache behaupten.

---

❓ **Q6 – Reaktionsfeedback**: Soll beim normalen Tippen die ausgewählte/abgewählte Reaktion wie bisher sofort sichtbar aktualisiert werden, aber ohne dass sich dabei kurz eine Personenansicht oder ein Menü öffnet? Bei einem fehlgeschlagenen Speichern würde die bestehende Fehler-/Rücksetzlogik erhalten bleiben.

➡️ **Meine Empfehlung**: Ja, unmittelbares Reaktionsfeedback beibehalten; nur die unerwünschte kurze Menüwirkung vermeiden.

---

❓ **Q7 – Begriff im Glossar**: Für Issue und Glossar schlage ich „Reaktion (Reaction)“ als ein Emoji-Signal vor, das eine Person einem Termin oder Kommentar hinzufügt und später wieder entfernen kann. Mehrere Personen können dasselbe Emoji verwenden. Passt diese fachliche Beschreibung, und darf ich sie als neuen Glossarbegriff ergänzen? Die bereits vorhandenen, nicht zu diesem Thema gehörenden Änderungen in `GLOSSARY.md` lasse ich unangetastet.

➡️ **Meine Empfehlung**: Ja. Das dokumentiert den Begriff ohne technische Implementierungsdetails.

### Nutzer: A2 zu Q5–Q7

- Q5: „deine empfehlung“
- Q6: „deine empfehlung“
- Q7: „deine empfehlung“

### Assistent: Verständigungsbestätigung

## Gemeinsames Verständnis – bitte bestätigen

- **Originalproblem:** Beim Reagieren wurde ein kurzes Flackern mit Menü-Anmutung beobachtet. Du kannst es derzeit nicht genauer reproduzieren; Ursache und exakte Schritte bleiben daher ausdrücklich unbekannt.
- **Umfang:** Nur Android, für Reaktionen sowohl am Termin als auch an Kommentaren. Web, Backend und sonstige Reaktionsregeln bleiben unverändert.
- **Bedienung:** Ein normaler Tipp an beliebiger Stelle des Reaktions-Chips fügt die eigene Reaktion hinzu oder entfernt sie. Nur ein langer Druck öffnet die Liste der Personen, die dieses Emoji verwendet haben. Es gibt keinen separaten normalen Tipp auf die Anzahl zum Öffnen der Liste. Für Screenreader bleibt eine separate, beschriftete Barrierefreiheitsaktion verfügbar.
- **Feedback:** Die eigene Reaktion aktualisiert sich unmittelbar; beim Tippen öffnet sich kein kurzes Menü oder Personenfenster. Bestehende Fehler- und Rücksetzlogik bleibt erhalten.
- **Personenansicht:** Den bisherigen Dialog durch ein Material-3-Bottom-Sheet ersetzen, mit Emoji/„Reaktionen“, klaren Namenszeilen und den bestehenden Lade-, Leer-, Fehler/Wiederholen- und Mehr-laden-Zuständen. Die API stellt Namen, keine Profilbilder bereit.
- **Begriffe:** Der Glossarbegriff „Reaction (Reaktion)“ ist wie vorgeschlagen ergänzt. Deine vorherigen Änderungen in `GLOSSARY.md` sind erhalten.

Ich habe noch keinen GitHub-Issue-Entwurf erstellt und nichts implementiert. Nach deiner Bestätigung erstelle ich den vollständigen Issue-Entwurf zur Prüfung; Veröffentlichung und Umsetzung werden danach jeweils separat freigegeben.

Ist das die gemeinsame Verständigung?

### Nutzer: A3

„Ja, das ist korrekt“

</details>
