# Android: Feste Kommentareingabe verdeckt Kommentarreaktionen

## Originalnotiz

> Reaktion überlagert kommentarfeld

Zum Fehler wurde ein Screenshot der Android-Terminansicht bereitgestellt. Er zeigt
den unteren Kommentarbereich teilweise hinter der festen Nachrichteneingabe. Der
Screenshot enthält die Beispieltexte „test“ und „noch ein test“, die Avatar-Initiale
„L“ sowie die Android-Statusleiste. Das Bild ist in diesem Entwurf nicht eingebettet
und wurde nicht zur Veröffentlichung vorbereitet.

## Problem und Ziel

Beim Reagieren auf einen Kommentar wird der untere Kommentar- beziehungsweise
Reaktionsbereich von der festen Eingabezeile verdeckt. Das Verhalten wurde auf
einem Samsung Galaxy S22 als reproduzierbar gemeldet und tritt laut Nutzer sowohl
bei geschlossener als auch geöffneter Bildschirmtastatur sowie unabhängig von der
Scrollposition auf.

Ziel ist, die Kommentareingabe weiterhin fest am unteren Rand zu halten, ohne
Kommentare oder ihre Reaktionen darunter zu verdecken. Eine nach einer Reaktion
betroffene Zeile soll vollständig sichtbar und bedienbar bleiben; falls nötig,
wird nur so weit gescrollt, dass die Zeile sichtbar ist.

## Reproduktion und Verhalten

1. In der Android-App die Terminansicht mit Kommentaren öffnen.
2. Auf den Reaktions-Chip eines Kommentars tippen oder über „Reaktion hinzufügen“
   ein Emoji auswählen.
3. Das untere Kommentarfeld beziehungsweise die letzte Kommentar-/Reaktionszeile
   wird wie im Screenshot teilweise verdeckt.

Der Nutzer berichtet, dass der Effekt unabhängig davon auftritt, welcher Kommentar
gewählt wird, auf welchem Weg das Emoji hinzugefügt wird, an welcher Scrollposition
die Liste steht und ob die Bildschirmtastatur geöffnet ist. Als Gerät ist ein
Samsung Galaxy S22 bestätigt; Android- und One-UI-Version sind unbekannt.

**Erwartet:** Die Eingabe bleibt fest am unteren Rand. Der scrollbare Inhalt
berücksichtigt den belegten Platz, sodass die betroffene Kommentar- und
Reaktionszeile nicht hinter der Eingabe liegt und vollständig erreichbar ist.
Nach dem Reagieren bleibt die betreffende Zeile sichtbar; wenn erforderlich,
erfolgt nur eine minimale Scrollkorrektur.

**Ursache:** Nicht diagnostiziert. Die Reproduktion beschreibt das beobachtete
Verhalten und behauptet keine bestimmte technische Ursache.

## Bestätigtes Konzept

- Die Änderung betrifft nur Kommentare und Kommentarreaktionen in der Android-Terminansicht. [Q3/A3, Q12/A12]
- Die Nachrichteneingabe bleibt am unteren Rand fixiert. [Q4/A4]
- Kommentare und Reaktionen werden nicht von der Eingabezeile verdeckt. Die Zeile, auf die reagiert wurde, bleibt vollständig sichtbar und bedienbar; bei Bedarf wird nur minimal gescrollt. [Q11/A11]
- Das Verhalten gilt bei offener und geschlossener Bildschirmtastatur. [Q5/A5, Q14/A14]
- Bestehende Reaktionschips können weiterhin angetippt und neue Emojis über die Reaktionsauswahl hinzugefügt werden. Reaktionsregeln, Zähler und Berechtigungen ändern sich nicht. [Q8/A8, Q15/A15]
- Es handelt sich um einen eigenständigen Fehlerbericht. Der lokale Entwurf zur kompakteren Kommentardarstellung ist verwandter Kontext, wird aber nicht automatisch mit diesem Bericht zusammengeführt. [Q6/A6]
- Der Screenshot dient als visuelle Referenz; er ist diesem lokalen Entwurf nicht beigefügt. Eine Veröffentlichung des Bildes bedarf einer separaten Prüfung.

## Umfang und Ausschlüsse

Nur die Android-Terminansicht einschließlich ihrer Kommentareingabe,
Kommentarzeilen und Kommentarreaktionen.

Nicht betroffen sind Web, Aufgabenkommentare, Kalendernotizen, Backend,
Datenverträge oder die fachliche Reaktionslogik.

## Lokale Codebefunde

Stand: lokaler Arbeitsstand untersucht; nicht als gegen den veröffentlichten
Hauptbranch verifiziert auszugeben.

- `android/app/src/main/kotlin/com/timeleaf/ui/event/EventDetailScreen.kt`:
  `Scaffold.bottomBar` zeigt `CommentInputBar`; die `EventDetailContent`-Liste
  erhält den Scaffold-Innenabstand.
- Dieselbe Datei: Kommentare und ihre `ReactionsBar`-Komponenten werden in einer
  `LazyColumn` gerendert. Die Kommentarreaktionen liegen direkt unter der jeweiligen
  Sprechblase.
- Dieselbe Datei: `CommentInputBar` verwendet `imePadding()`. Daraus allein folgt
  nicht, ob die beobachtete Überdeckung durch die Tastaturinsets, die scrollbare
  Listenfläche oder eine Änderung nach einer Reaktion entsteht.
- `android/app/src/test/kotlin/com/timeleaf/ui/design/DesignRenderingTest.kt`
  enthält bereits Compose-Darstellungstests für die Terminansicht und
  Kommentarreaktionen.
- Der lokale Entwurf `docs/issues/android-compact-event-comments-draft.md`
  enthält bereits ein verwandtes Abnahmekriterium zur nicht verdeckten letzten
  Reaktionszeile. Er ist ein lokales Dokument, kein verifizierter GitHub-Issue-Link.

## Abwägungen und offene Punkte

- Die Eingabezeile fest zu halten entspricht dem bestätigten Ziel; der scrollbare
  Inhaltsbereich muss daher ihren Platz auch am Listenende und bei geöffneter
  Tastatur berücksichtigen.
- Eine minimale Scrollkorrektur hält die direkt betroffene Reaktionszeile sichtbar,
  ohne bei Aktionen weiter oben unnötig die Leseposition zu verändern.
- Android- und One-UI-Version sowie die technische Ursache bleiben unbekannt.
- Ein ADR ist nicht erforderlich: Es ist eine reversible Korrektur des Layouts
  und Scrollverhaltens ohne Architektur- oder Datenmodellentscheidung.

## Verifizierbare Abnahmekriterien

- [ ] In der Android-Terminansicht überdeckt die feste Kommentareingabe weder
  Kommentartext noch Reaktionschips; die letzte Kommentar- und Reaktionszeile kann
  vollständig oberhalb der Eingabe angezeigt und bedient werden. [Q1/A1, Q9/A9]
- [ ] Das gilt nach dem Antippen eines vorhandenen Reaktions-Chips und nach dem
  Hinzufügen eines Emojis über die Auswahl, unabhängig davon, welcher Kommentar
  gewählt wurde. [Q8/A8, Q13/A13, Q15/A15]
- [ ] Das Verhalten ist unabhängig von der Scrollposition und funktioniert mit
  geöffneter wie geschlossener Bildschirmtastatur. [Q14/A14, Q18/A18]
- [ ] Die Nachrichteneingabe bleibt am unteren Rand fixiert; eine notwendige
  Scrollkorrektur erhält die übrige Leseposition soweit möglich. [Q4/A4, Q11/A11]
- [ ] Bestehende Reaktionsregeln, Auswahl, Zähler, Berechtigungen und
  Kommentarverhalten bleiben unverändert.
- [ ] Der Fehler ist in gezielten Compose-/Darstellungstests abgedeckt und nach
  Möglichkeit zusätzlich auf einem Samsung Galaxy S22 visuell geprüft.
- [ ] Web, Aufgabenkommentare, Kalendernotizen, Backend und Datenverträge bleiben
  unverändert. [Q3/A3]

## Prüfplan

1. Compose-Test mit mehreren Kommentaren und sichtbaren Kommentarreaktionen
   erstellen oder erweitern; den Reaktions-Chip eines Kommentars sowie die
   Emoji-Auswahl bedienen.
2. Tatsächliche Bounds von Eingabe, Kommentartext und Reaktionszeile prüfen:
   keine Überlappung, und die reagierte Zeile ist vollständig sichtbar und
   bedienbar.
3. Die Abdeckung bei unterschiedlichen Scrollpositionen und mit offener sowie
   geschlossener Tastatur prüfen.
4. Vorhandenes Reaktionsverhalten (Chip-Auswahl, Emoji hinzufügen, Zähler und
   eigene Reaktion) auf unverändertes Verhalten prüfen.
5. Den Screenshot-/Layoutfall soweit verfügbar auf einem Samsung Galaxy S22
   gegenprüfen; Android-/One-UI-Version dabei erfassen, wenn verfügbar.
6. Geänderte Android-Compose-Tests und Kotlin-Kompilierung ausführen.

## Begriffe und Dokumentationsstand

Der Glossarbegriff **Reaction (Reaktion)** bleibt passend:

> An emoji signal that a person adds to an event or comment. The person can remove their own reaction, and multiple people may use the same emoji.

Der geklärte Begriff **Event Comment (Termin-Kommentar)**:

> An entry in an event's discussion, distinct from a calendar memo or a private event note.

Quelle: `GLOSSARY.md`, lokaler Arbeitsstand. Der ergänzte Termin-Kommentar-Begriff
ist nicht als auf GitHub veröffentlichter Glossareintrag verifiziert. Ein ADR ist
nicht erforderlich.

## Freigabehinweise (nicht Teil des Issue-Bodys)

Veröffentlicht nach ausdrücklicher Freigabe im privaten Repository
`Pr3st0n007/TimeLeaf`: https://github.com/Pr3st0n007/TimeLeaf/issues/203.
Die Sichtbarkeit wurde über `gh repo view` als **PRIVATE** bestätigt.

Der Screenshot wurde gemäß Freigabe nicht angehängt. Der veröffentlichte
Issue-Body erwähnt seine sichtbaren Testkommentare, die Initiale „L“ und
Statusleisteninhalte. Geplante Issue-Kommentare: keine; das vollständige
Interviewprotokoll passt in den Issue-Body. Dieser Freigabehinweis ist nicht Teil
des veröffentlichten Issue-Bodys.

## Vollständiges verfügbares Interviewprotokoll

Die folgenden Fragen und Antworten sind nach den sichtbaren Runden geordnet.
Antworten wurden über strukturierte Felder übermittelt und hier einschließlich
Schreibweise und Korrekturen wörtlich wiedergegeben. Der Originalnotizwortlaut
steht oben.

<details>
<summary>Interview: Q1–Q18 und Verständigungsbestätigung</summary>

### Assistent: Runde 1

## Runde 1 – offene Fragen

Der Screenshot zeigt am unteren Rand einen teilweise sichtbaren Kommentar hinter der festen Nachrichteneingabe. Im Code liegen die Eingabe in der `Scaffold`-Leiste und Kommentare samt Reaktionen in einer scrollbaren Liste. Daraus allein lässt sich nicht ableiten, ob wirklich eine Überlagerung vorliegt, an welcher Scrollposition das Bild aufgenommen wurde oder wodurch sie entsteht. Ein lokaler, noch nicht veröffentlichter Entwurf zur kompakteren Kommentardarstellung enthält bereits die verwandte Anforderung, dass die Eingabezeile die letzte Reaktionszeile nicht verdeckt.

Bitte beantworte die Fragen unten; kurze Antworten wie „deine Empfehlung“ oder „weiß ich nicht“ sind in Ordnung. Ich implementiere und veröffentliche während dieses Interviews nichts.

❓ **Q1 – Was überlagert was?** Meinst du, dass die feste Nachrichteneingabe den letzten Kommentar bzw. dessen Reaktions-Chips verdeckt, wie es im Screenshot aussieht? Oder überlagert ein Reaktions-Chip/-Menü das Eingabefeld, oder ist etwas anderes gemeint? Empfehlung: den sichtbaren Screenshot-Befund als mögliches Verdecken des letzten Kommentars festhalten, ohne daraus schon eine Ursache abzuleiten.

❓ **Q2 – Reproduktion:** Falls du es weißt: Welche Schritte führen dazu, auf welchem Gerät/Android-Version und mit welcher Scrollposition bzw. geöffnetem Keyboard? Lässt es sich aktuell wiederholen? Empfehlung: Wenn nicht reproduzierbar, nur Screenshot und diese Unsicherheit dokumentieren; keine Ursache behaupten.

❓ **Q3 – Umfang:** Soll es nur um die Android-Terminansicht und ihre Kommentare/Reaktionen gehen, oder auch um andere Kommentarbereiche bzw. Web? Empfehlung: vorerst nur Android-Terminansicht, passend zum Screenshot; andere Bereiche ausschließen.

❓ **Q4 – Gewünschtes Verhalten:** Soll die Nachrichteneingabe unten fest stehen bleiben, während die Kommentarliste genug Scrollraum erhält, damit der letzte Kommentar einschließlich Reaktions-Chips vollständig oberhalb der Eingabe sichtbar und bedienbar ist? Empfehlung: ja, feste Eingabe beibehalten und letzte Kommentar-/Reaktionszeile freiscrollbar machen.

❓ **Q5 – Bildschirmtastatur:** Soll das Verhalten auch bei geöffneter Tastatur gelten: Eingabe bleibt oberhalb der Tastatur, und der letzte Kommentar samt Reaktionen kann weiterhin vollständig sichtbar gemacht werden? Empfehlung: ja, diesen Zustand ausdrücklich in die Abnahme aufnehmen.

❓ **Q6 – Verhältnis zum lokalen Entwurf:** Es gibt bereits einen lokalen, unveröffentlichten Entwurf zur kompakteren Kommentardarstellung mit einem verwandten Kriterium gegen verdeckte letzte Reaktionszeilen. Ist deine Notiz ein eigenständiger Fehlerbericht oder Feedback zu diesem Entwurf? Empfehlung: als eigenständigen Fehlerbericht behandeln und den verwandten Entwurf nur als lokalen Kontext erwähnen; nicht automatisch zusammenführen.

❓ **Q7 – Vollständigkeit der Originalnotiz:** Ist „Reaktion überlagert kommentarfeld“ der vollständige Wortlaut deiner OneNote-Notiz, oder gab es noch einen Beschreibungstext? Empfehlung: den Wortlaut genau so als vollständige Notiz erfassen, sofern kein weiterer Text vorhanden ist.

### Nutzer: A1 zu Q1–Q7

- Q1: „ja“
- Q2: „ja, reproduzierbar. auf meinem gaklayx s22. ich habe ienfahc nur reagiert auf eine nachricht“
- Q3: „voerst nur android“
- Q4: „deine Empfehlung“
- Q5: „deine Empfehlung“
- Q6: „deine Empfehlung“
- Q7: „ja“

### Assistent: Runde 2

## Runde 2 – Reproduktion und erwartetes Verhalten

Danke. Ich halte deine bisherigen Antworten so fest: Der Screenshot zeigt aus deiner Sicht das Verdecken des unteren Kommentars bzw. seiner Reaktionszeile; der Fehler ist reproduzierbar, wenn du auf eine Nachricht reagierst, auf einem „gaklayx s22“; Umfang zunächst nur Android. Die Eingabe soll fest bleiben, auch der Zustand mit geöffneter Tastatur zählt, die Notiz ist eigenständig neben dem lokalen Entwurf und der Originalwortlaut ist vollständig.

Im Code stehen Kommentarreaktionen unter der Sprechblase in der scrollbaren Liste; die Eingabe ist eine separate feste untere Leiste. Die technische Ursache ist noch offen. Bitte präzisiere die folgenden Punkte, soweit du sie weißt.

❓ **Q8 – Welche Reaktion und welcher Kommentar?** Hast du auf einen bereits angezeigten Emoji-Chip getippt oder über „Reaktion hinzufügen“ ein Emoji gewählt? War es der unterste/neueste Kommentar oder ein anderer? Empfehlung: als konkrete Reproduktion „Kommentarreaktion am untersten Kommentar“ erfassen, sofern das zutrifft; bitte Abweichungen nennen.

❓ **Q9 – Was genau ist verdeckt?** Nach dem Reagieren: Liegt der Reaktions-Chip selbst hinter/auf dem Eingabefeld, wird der Kommentar abgeschnitten, oder ist nur die Reaktionszeile nicht sichtbar? Bleibt das Eingabefeld normal bedienbar? Empfehlung: den sichtbaren Effekt genau beschreiben und nicht „Überlagerung“ weiter verallgemeinern, wenn es konkret um Abschneiden/Verdecken geht.

❓ **Q10 – Zustand beim Auftreten:** Passiert es mit geschlossener oder geöffneter Bildschirmtastatur, und musst du vorher bis ans Ende der Kommentare scrollen? Falls bekannt: meinst du tatsächlich ein Samsung Galaxy S22, und welche Android-/One-UI-Version? Empfehlung: nicht bekannte Versionsdaten als unbekannt kennzeichnen.

❓ **Q11 – Verhalten direkt nach der Reaktion:** Soll nach dem Reagieren die betroffene Reaktionszeile vollständig oberhalb des festen Eingabefelds sichtbar sein? Empfehlung: ja; bei einer Reaktion nahe dem Listenende nötigenfalls gerade weit genug nachscrollen, während die übrige Leseposition erhalten bleibt.

❓ **Q12 – „Nachricht“ präzisieren:** Bestätigst du, dass du mit „Nachricht“ einen Kommentar zum Termin meinst (nicht die allgemeine Terminreaktion oben auf der Seite)? Empfehlung: ja, da im Screenshot Kommentarblasen und Kommentarreaktionen zu sehen sind.

### Nutzer: A2 zu Q8–Q12

- Q8: „bei allen kommentaren. einfach ein emoji chip ja“
- Q9: „so wie im screenshot zu sehen“
- Q10: „immer“
- Q11: „deine Empfehlung“
- Q12: „ja“

### Assistent: Runde 3

## Runde 3 – letzte Reproduktionsdetails

Danke. „So wie im Screenshot“ nehme ich als sichtbaren Effekt: Die feste Eingabe liegt vor dem unteren Kommentar; du bestätigst, dass es nach dem Reagieren auftritt. „Einfach ein Emoji-Chip“ klingt nach Antippen eines vorhandenen Reaktions-Chips, und „bei allen Kommentaren“ könnte bedeuten, dass der Fehler unabhängig davon auftritt, welchen Kommentar du antippst. Noch sind „immer“ und die genaue Geräteangabe mehrdeutig. Bitte kläre nur, was du sicher weißt; Unbekanntes halte ich als unbekannt fest.

❓ **Q13 – „Bei allen Kommentaren“:** Meinst du, dass du auf den Reaktions-Chip irgendeines Kommentars tippen kannst und danach der untere Kommentar/dessen Reaktion hinter der festen Eingabe verschwindet? Oder ist nur der unterste Kommentar betroffen? Empfehlung: festhalten, dass jede Kommentarreaktion den Fehler auslösen kann, falls das tatsächlich so ist; andernfalls nur den reproduzierten Fall nennen.

❓ **Q14 – „Immer“ und Tastatur:** Bedeutet „immer“, dass es sowohl mit geschlossener als auch geöffneter Bildschirmtastatur auftritt, oder meinst du etwas anderes (z. B. bei jedem Kommentar)? Der Screenshot zeigt eine geschlossene Tastatur. Empfehlung: nur die Zustände als reproduziert aufführen, die du tatsächlich gesehen hast; beide Zustände dürfen trotzdem Teil der Abnahme sein.

❓ **Q15 – genauer Tippablauf:** War es ein Tipp auf einen bereits sichtbaren Emoji-Reaktions-Chip (z. B. Herz/Traurig) oder hast du erst „Reaktion hinzufügen“ und dann ein Emoji gewählt? Empfehlung: den kürzesten tatsächlich reproduzierbaren Ablauf angeben; falls du es nicht mehr weißt, als unklar markieren.

❓ **Q16 – Geräteangabe:** Meintest du mit „gaklayx s22“ ein Samsung Galaxy S22? Falls Android- oder One-UI-Version bekannt ist, nenne sie; sonst reicht das bestätigte Modell. Empfehlung: Modell normalisiert als Galaxy S22 angeben und nicht bekannte Versionsdaten offenlassen.

### Nutzer: A3 zu Q13–Q16

- Q13: „deine Empfehlung“
- Q14: „ja“
- Q15: „egal wierum, kommentarfeld wird immer überlagert, wie im screenshot“
- Q16: „ja“

### Assistent: Runde 4

## Runde 4 – Scrollposition

Ich notiere die bisherigen Antworten: Samsung Galaxy S22; Kommentarreaktion durch Antippen eines vorhandenen Chips oder Hinzufügen eines Emojis; der untere Kommentar beziehungsweise seine Reaktionszeile wird wie im Screenshot durch die feste Eingabe verdeckt; laut deiner Bestätigung sowohl bei geöffneter als auch geschlossener Tastatur. Android-/One-UI-Version ist nicht bekannt.

Musst du vor dem Reagieren bis zu den neuesten Kommentaren ans Listenende scrollen, damit es auftritt? Oder tritt es auch bei anderer Scrollposition auf? Wenn du es nicht weißt, halte ich die Scrollvoraussetzung ausdrücklich als nicht isoliert fest.

❓ **Q17 – Scrollposition vor dem Reagieren:** Beschreibe kurz, ob du vorher bis ganz nach unten scrollen musst, ob es bei jeder Scrollposition passiert, oder ob das nicht bekannt ist. Empfehlung: wenn nicht bekannt, keine Scrollvoraussetzung erfinden und diese Lücke im Issue markieren.

### Nutzer: A4 zu Q17

- Q17: „immer“

### Assistent: Runde 5

Mit „immer“ bin ich mir bei der Scrollposition noch nicht sicher: Meinst du, dass der Fehler unabhängig von der Scrollposition auftritt, oder dass du vor jeder Reaktion erst bis zum Ende scrollen musst?

❓ **Q18 – Bedeutung von „immer“:** Wähle kurz: unabhängig von der Scrollposition / nur nach Scrollen ans Ende / kann ich nicht genauer sagen. Empfehlung: „unabhängig von der Scrollposition“ nur übernehmen, wenn du es tatsächlich so beobachtet hast.

### Nutzer: A5 zu Q18

- Q18: „ja, unabhängig von scrollposition“

### Assistent: Verständigungsbestätigung

#### Gemeinsames Verständnis – bitte bestätigen oder korrigieren

- **Originalnotiz:** „Reaktion überlagert kommentarfeld“ ist die vollständige Notiz. Der beigefügte Screenshot zeigt, wie die feste Nachrichteneingabe am unteren Rand den darunterliegenden Kommentar beziehungsweise dessen Reaktionszeile verdeckt.
- **Reproduktion:** Auf einem Samsung Galaxy S22 tritt das Problem in der Android-Terminansicht bei Kommentarreaktionen auf. Das Antippen eines vorhandenen Emoji-Chips und das Hinzufügen eines Emojis führen gleichermaßen zum Effekt; es ist unabhängig davon, welcher Kommentar beziehungsweise welche Scrollposition betroffen ist. Du bestätigst das Auftreten sowohl bei geöffneter als auch geschlossener Bildschirmtastatur. Android- und One-UI-Version sind unbekannt.
- **Sollverhalten:** Die Eingabe bleibt fest am unteren Rand. Kommentare und Reaktionen werden nicht darunter verdeckt; nach einer Reaktion bleibt die betreffende Zeile vollständig sichtbar und bedienbar. Falls nötig, wird nur so weit gescrollt, dass die Zeile sichtbar ist, ohne die übrige Leseposition unnötig zu verändern.
- **Umfang:** Nur Android-Kommentare in der Terminansicht. Andere Plattformen, Aufgabenkommentare und Kalendernotizen sind ausgeschlossen.
- **Beziehung zu vorhandener Arbeit:** Dies ist ein eigenständiger Fehlerbericht. Der vorhandene lokale, unveröffentlichte Entwurf zur kompakteren Kommentardarstellung ist verwandter Kontext, wird aber nicht automatisch zusammengeführt.
- **Unbekannt/zu vermeiden:** Die technische Ursache ist nicht diagnostiziert; es wird kein konkreter Implementierungsfehler behauptet.
- **Prüfplan:** Compose-/Darstellungstests für Kommentarreaktionen und feste Eingabe, beide Tastaturzustände, Scrollpositionen und Sichtbarkeit/Bedienbarkeit der letzten Reaktionszeile; soweit möglich zusätzlich auf dem Galaxy S22.

Ist das unser vollständiges gemeinsames Verständnis? Nach deiner Bestätigung erstelle ich den vollständigen Issue-Entwurf zur Prüfung. Ich implementiere und veröffentliche weiterhin nichts, bis du diese Schritte jeweils gesondert freigibst.

### Nutzer: A6 – Antwort auf die Verständigungsbestätigung

- Zunächst wurde keine Antwort übermittelt.
- Auf die anschließende Bitte „Bitte bestätige noch ausdrücklich, ob das oben zusammengefasste gemeinsame Verständnis korrekt ist. Ohne diese Bestätigung erstelle ich noch keinen Issue-Entwurf.“ antwortete der Nutzer: „ja“

</details>
