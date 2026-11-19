# Entwurf zur Prüfung: Private Terminnotiz in der Android-Terminansicht

**Status:** Lokaler Entwurf. Nicht veröffentlicht, nicht zur Umsetzung freigegeben.

## Review-Metadaten (nicht Teil des Issue-Bodys)

- **Zielrepository:** `Pr3st0n007/TimeLeaf`, vom Toolzugriff als **privates Repository** verifiziert.
- **Vorgeschlagener Issue-Titel:** `Android: Private Terminnotiz positionieren und Änderungsaktionen verfeinern`
- **Vollständige Implementierungsfreigabe:** noch nicht erteilt.
- **Lokaler Arbeitsstand:** Der bestehende Arbeitsbaum enthält Änderungen und unversionierte Issue-Entwürfe von anderen Arbeiten. Sie wurden nicht verändert.
- **Screenshot:** Ein dunkler Android-Screenshot wurde als Teil der Originalnotiz bereitgestellt. Er enthält unter anderem einen Kalendernamen und Gerätedetails. Das Bild wird diesem Entwurf nicht beigefügt; für eine Veröffentlichung mit Bild wäre eine Redaktion erforderlich.
- **Kommentarlimit:** Nicht voraussichtlich erforderlich. Der vollständige verfügbare Interviewtext passt in den Issue-Body; zusätzliche nummerierte Kommentare sind nicht geplant.

---

# Issue-Body

## Originalnotiz

> Private notiz vielleicht
> verschieben? Sehr weit oben und präsent. Wenn private notiz geändert, dann
> soll der speicher oder zurücksetzen knopf kommen. es soll app design technisch schön für den end user sein

Zusätzlich wurde ein dunkler Android-Screenshot der Terminansicht bereitgestellt. Er zeigt die private Notiz direkt unter dem Datumsbereich, oberhalb von Kalender und Wiederholung. Wegen des sichtbaren Kalendernamens und weiterer Gerätedetails wird das Bild im Issue zunächst nicht angehängt.

Im Interview ergänzte der Nutzer den Gestaltungsanspruch mit:

> wunderschöne für den user funktionale UI!!!!

## Problem und Ziel

Die private Terminnotiz ist in der aktuellen Android-Terminansicht sehr hoch und visuell präsent angeordnet. Der Button „Private Notiz speichern“ wird dauerhaft angezeigt, auch wenn keine Änderung vorliegt. Eine lokale Rücksetzfunktion fehlt. Dadurch lässt sich nicht sofort erkennen, ob überhaupt ein speicherbarer Änderungszustand besteht.

Ziel ist eine funktionale, ruhige und gut lesbare Material-3-Oberfläche: Terminkerninformationen zuerst, die persönliche Notiz danach als deutlich erkennbare, aber weniger dominante Sektion. Aktionen erscheinen erst bei einer echten Änderung.

### Reproduktion des aktuellen Zustands

1. In der Android-App einen online verfügbaren Termin mit vollständiger Sichtbarkeit öffnen.
2. Die private Notiz unmittelbar nach dem Titel-/Datumsbereich finden.
3. Den vorhandenen Text nicht verändern: „Private Notiz speichern“ ist trotzdem sichtbar.
4. Den Text ändern: Es gibt keinen separaten lokalen „Zurücksetzen“-Pfad.
5. Die Terminansicht verlassen: Für diese Textänderung wird derzeit kein Unsaved-Changes-Schutz verwendet.

**Ist:** Die Notiz steht vor Kalender-, Wiederholungs-, Orts- und Linkangaben; die Speichern-Aktion ist dauerhaft vorhanden, während ein Zurücksetzen der lokalen Bearbeitung fehlt.

**Soll:** Nach den Kern-Termininformationen folgt eine kompakte Notizsektion. Nur ein geänderter Entwurf zeigt „Zurücksetzen“ und „Speichern“. Ein Speichern- oder Verlassen-Fehler darf den Entwurf nicht verlieren.

## Bestätigtes Konzept

- Nur die Android-Terminansicht wird geändert. Web, Backend-Vertrag, Datenmodell und andere Android-Ansichten bleiben unverändert. [Q5/A1]
- Die private Terminnotiz steht nach den Kern-Termininformationen (Beschreibung, Kalender, Wiederholung, Ort, Link) und vor Beteiligten/Aktionen/Kommentaren. Sie bleibt damit direkt erreichbar, dominiert aber nicht länger den Einstieg in den Termin. [Q1/A1]
- Die Notiz bleibt pro Nutzer privat, nur bei voller Terminsicht sichtbar und nur online bearbeitbar. Die bestehende Grenze von 4.000 Zeichen sowie die vorhandene API bleiben erhalten. [Q5/A1]
- Die Sektion wird als dezente Material-3-Fläche gestaltet: klarer Titel, kurzer Hinweis „Nur für dich sichtbar“, kein doppelt wiederholtes Label und keine überflüssigen schweren Rahmen oder Linien. [Q6/A2]
- Das Eingabefeld ist mehrzeilig, beginnt mit mehreren Zeilen, wächst nur begrenzt und scrollt bei längerem Inhalt intern. [Q8/A2]
- „Zurücksetzen“ und „Speichern“ erscheinen nur, wenn der lokale Entwurf vom zuletzt gespeicherten Text abweicht. Im unveränderten Zustand gibt es keine Aktionsleiste. [Q2/A1]
- „Zurücksetzen“ verwirft ausschließlich die aktuelle lokale Bearbeitung und stellt den letzten gespeicherten Text wieder her. Es wird keine Serveraktion ausgelöst. [Q3/A1]
- Die Aktionen stehen unter dem Feld: „Zurücksetzen“ als Textaktion und „Speichern“ rechtsbündig als primäre, gefüllte Aktion. Während des Speicherns sind beide gesperrt und eine Fortschrittsanzeige ist sichtbar. [Q7/A2]
- Nach erfolgreichem Speichern verschwindet die Aktionsleiste. Bei einem Fehler bleibt der geänderte Entwurf erhalten, die Aktionen werden wieder verfügbar und die bestehende verständliche Fehlermeldung erscheint. [Q9/A2]
- Beim Verlassen mit ungespeichertem Text nutzt die Terminansicht den vorhandenen Unsaved-Changes-Schutz mit „Weiter bearbeiten“, „Verwerfen und verlassen“ und „Speichern und verlassen“, soweit die Speicherbedingung erfüllt werden kann. [Q4/A1, Q10/A2]
- Hell-/Dunkeldesign, schmale Breite und vergrößerte Schrift gehören zur visuellen Abnahme. Die Oberfläche muss funktional, zugänglich und visuell ruhig sein. [Q6/A2; Zusatz des Nutzers]

## Umfang und Ausschlüsse

Nur die Platzierung, visuelle Darstellung und der lokale Änderungs-/Speicherfluss der privaten Terminnotiz auf der Android-Terminansicht.

Explizit ausgeschlossen:

- Änderungen an Web oder Backend.
- Änderungen an Inhalt, Eigentum oder Sichtbarkeitsregeln der privaten Notiz.
- Offline-Erstellung oder lokale dauerhafte Speicherung der privaten Notiz.
- Änderungen an Kommentar-, Teilnehmer-, Kalender- oder Berechtigungsfunktionen.
- Ein neuer globaler Speicherbutton oder eine Umbauaktion für die gesamte Terminansicht.

Keine Umsetzung wurde beauftragt. Die Bestätigung dieses Konzepts ist weder Veröffentlichungs- noch Implementierungs- oder Abschlussfreigabe.

## Lokale Codebefunde

Stand: Aktueller Arbeitsbaum geprüft. Vor einer Umsetzung muss der Code erneut gegen den dann gültigen Stand geprüft werden.

- `android/app/src/main/kotlin/com/timeleaf/ui/event/EventDetailScreen.kt`: `eventDetails` rendert `PrivateNoteEditor` direkt nach der optionalen Beschreibung und vor dem Metadatenblock für Kalender und Wiederholung.
- Dieselbe Datei: `PrivateNoteEditor` enthält aktuell Überschrift, Datenschutzhinweis, `OutlinedTextField` und einen dauerhaft gerenderten `TextButton` zum Speichern. Es gibt keine Dirty-Prüfung und keine Zurücksetzen-Aktion.
- `android/app/src/main/kotlin/com/timeleaf/ui/event/EventDetailViewModel.kt`: `PrivateNoteState` hält den zuletzt geladenen beziehungsweise gespeicherten Notiztext sowie `saving` und `error`. `savePrivateNote` prüft Sichtbarkeit, Online-Zustand, 4.000-Zeichen-Grenze und Nutzerzugehörigkeit vor dem API-Aufruf.
- `android/app/src/main/kotlin/com/timeleaf/ui/settings/SettingsComponents.kt`: `SettingsSaveBar` ist ein vorhandenes Muster für „Aktionsleiste nur bei Änderungen“, Zurücksetzen/Verwerfen und primäres Speichern mit Fortschritt.
- `android/app/src/main/kotlin/com/timeleaf/ui/shared/UnsavedChangesGuard.kt`: Der vorhandene Guard unterstützt lokale Dirty-Zustände, Abbrechen/Weiterbearbeiten, Verwerfen und Verlassen sowie Speichern und Verlassen.
- `android/app/src/test/kotlin/com/timeleaf/ui/design/DesignRenderingTest.kt`: Der bestehende Test prüft private Notiz, Eingabegrenze, Speichern, Lade-/Fehlerzustand sowie eingeschränkte Sichtbarkeit und Offline-Ausblendung. Die neue Dirty-Aktionslogik, Position und das Mehrzeilenlayout sind noch zu ergänzen.
- `android/app/src/test/kotlin/com/timeleaf/ui/event/EventDetailViewModelTest.kt`: Die View-Model-Tests prüfen Laden, Speichern, 4.000-Zeichen-Grenze, Benutzerwechsel, eingeschränkte Sichtbarkeit und Fehler.

## Begriffe: Glossar-Snapshot

Quelle: `GLOSSARY.md`. Der relevante Begriff ist im aktuellen Arbeitsbaum vorhanden und beschreibt die bestehende Bedeutung; kein neuer Begriff wird eingeführt.

> **Private Event Note (Private Terminnotiz)**:
> A note associated with one event and visible only to the individual user for whom it is stored. It is distinct from a calendar memo.

Der Begriff „Zurücksetzen“ im Issue bezeichnet ausschließlich das lokale Zurücksetzen eines geänderten Entwurfs. Es ist nicht dasselbe wie das Löschen oder Speichern der privaten Notiz auf dem Server. Kein ADR ist für diese reversible UI- und Interaktionsänderung erforderlich.

## Abwägungen

- Eine lokale Aktionsleiste unter dem Feld hält Speichern und Zurücksetzen in direkter Nähe zum bearbeiteten Text. Ein globaler Sticky-Footer würde den Kontext verlassen und kann mit der fixierten Nachrichteneingabe kollidieren.
- Die Position nach den Terminkerninformationen reduziert die Dominanz der privaten Notiz, ohne sie hinter Menü oder Einklappen zu verstecken.
- Die Aktionen nur bei Dirty-Zustand zu zeigen reduziert visuellen Lärm, erfordert aber klare Berechnung zwischen lokalem Entwurf und gespeichertem Text.
- Ein Mehrzeilenfeld verbessert Lesbarkeit und Bearbeitung, muss jedoch durch eine feste Maximalhöhe daran gehindert werden, die übrige Terminansicht unbrauchbar lang zu machen.
- Das bestehende Unsaved-Changes-Muster soll wiederverwendet werden, statt einen abweichenden Dialog zu erfinden.
- Eine kurze Erfolgsbenachrichtigung ist optional. Das primäre Erfolgssignal ist der konsistente Übergang zum sauberen Zustand, also das Verschwinden der Aktionsleiste ohne Fehler.
- Geräte- und Größenabnahme wird durch vorhandene Compose-Renderingtests unterstützt; eine reale Geräteprüfung bleibt von Verfügbarkeit abhängig.

## Offene Punkte

Keine offenen Produktentscheidungen aus dem Interview.

Umsetzungsdetails wie genaue Anzahl der Anfangszeilen, Ton-/Rahmenstufe, Iconwahl und konkrete Abstände werden innerhalb der bestätigten Richtung im bestehenden Material-3-Design bestimmt. Die vorhandene deutsche Beschriftung „Private Notiz“, „Nur für dich sichtbar“, „Zurücksetzen“ und „Speichern“ sowie die englischen und spanischen Entsprechungen sind beizubehalten oder konsistent zu ergänzen.

## Verifizierbare Abnahmekriterien

- [ ] Die private Terminnotiz erscheint online bei voller Sichtbarkeit nach Beschreibung/Kalender/Wiederholung/Ort/Link und vor Beteiligten/Aktionen/Kommentaren. [Q1/A1, Q5/A1]
- [ ] Die Sektion ist eine kompakte, dezente Material-3-Fläche mit klar erkennbarem Titel und Datenschutzhinweis; unnötige Doppel-Labels und schwere Rahmen fehlen. [Q6/A2]
- [ ] Das Eingabefeld unterstützt komfortable mehrzeilige Eingaben, hat eine begrenzte maximale sichtbare Höhe und bleibt bei langen Notizen intern scrollbar. [Q8/A2]
- [ ] Unveränderter Text zeigt weder „Zurücksetzen“ noch „Speichern“. [Q2/A1]
- [ ] Nach einer Änderung erscheinen beide Aktionen direkt unter dem Feld: Zurücksetzen links als Text, Speichern rechts als primäre gefüllte Aktion. [Q2/A1, Q7/A2]
- [ ] „Zurücksetzen“ stellt ohne API-Aufruf den zuletzt gespeicherten Text wieder her; danach ist der Zustand sauber und die Aktionen verschwinden. [Q3/A1]
- [ ] „Speichern“ verwendet den bestehenden API-Pfad, behält die 4.000-Zeichen-Grenze und speichert nur für den aktuellen Nutzer bei voller Sichtbarkeit und Online-Zustand. [Q5/A1]
- [ ] Während eines Speichervorgangs sind die Notizbearbeitung und beide Aktionen gesperrt; Fortschritt ist sichtbar. [Q7/A2]
- [ ] Ein Fehler erhält den geänderten Entwurf, blendet die Aktionen erneut ein und zeigt eine verständliche Fehlermeldung; der Fehler wird nicht als Erfolg dargestellt. [Q9/A2]
- [ ] Nach erfolgreichem Speichern ist der Entwurf sauber und die Aktionsleiste verschwindet; eine zusätzliche kurze Erfolgsbestätigung darf verwendet werden, ist aber nicht verpflichtend. [Q9/A2]
- [ ] Verlassen mit ungespeicherten Notizänderungen bietet „Weiter bearbeiten“, „Verwerfen und verlassen“ und „Speichern und verlassen“ über den vorhandenen Guard. [Q4/A1, Q10/A2]
- [ ] Bei Fehler von „Speichern und verlassen“ bleibt die Terminansicht mit dem geänderten Entwurf offen. [Q9/A2, Q10/A2]
- [ ] Bei `busy`, `title`, `none`, Offline-Zustand oder fehlendem Nutzerabgleich bleibt die private Notiz nicht sichtbar oder bearbeitbar. Bestehende Datenschutztests bleiben wirksam. [Q5/A1; bestehender Sicherheitsvertrag]
- [ ] Position, Feld, Aktionen und Fehlermeldung überlappen oder beschneiden nicht bei schmaler Breite, größerer Schrift, Hell-/Dunkeldesign, Tastatur und 4.000-Zeichen-Inhalt. Bedienelemente haben verständliche Screenreader-Semantik. [Q6/A2; Zusatz des Nutzers]
- [ ] Andere Android-Ansichten, Web, Backend und Berechtigungsregeln bleiben funktional und vertraglich unverändert. [Q5/A1]

## Prüfplan

1. Vor der Umsetzung den aktuellen Arbeitsstand prüfen und bestehende lokale Änderungen erhalten.
2. `DesignRenderingTest` um Dirty/clean, Position, mehrzeilige Darstellung, Aktionssichtbarkeit, Zurücksetzen, Speichern sowie Fehlerfall erweitern.
3. Den vorhandenen Unsaved-Changes-Guard für Navigation vom Termindetail prüfen, einschließlich „Weiter bearbeiten“, „Verwerfen und verlassen“ und „Speichern und verlassen“.
4. View-Model-Tests für erfolgreiche und fehlerhafte Speichervorgänge beibehalten oder ergänzen; insbesondere sicherstellen, dass ein Entwurf nach Fehler nicht verloren geht.
5. Hell und dunkel, 360/480 dp Breite, Schriftfaktoren 1,0/1,3, lange Notizen und Tastaturzustand visuell prüfen.
6. Bestehende Tests für Offline, eingeschränkte Sichtbarkeit, 4.000-Zeichen-Grenze, Privatheit und Nutzerzuordnung beibehalten.
7. Gezielte Android-Kompilierung, Lint und Unit-Tests ausführen. Beispiele aus `android/`: `./gradlew :app:testDebugUnitTest --console=plain`, `./gradlew :app:lintDebug --console=plain` und bei Bedarf `./gradlew :app:compileDebugKotlin --console=plain`.

Im Rahmen dieses Interviews wurden keine App-Tests ausgeführt und keine Implementierungsdateien geändert.

## Vollständiges verfügbares Interviewprotokoll

Die Originalnotiz und alle nachfolgenden sichtbaren Interviewfragen und Antworten sind unten in ihrer Reihenfolge und wörtlich beziehungsweise strukturell unverändert dokumentiert. Technische Zwischenmeldungen des Assistenten sind keine Interviewantworten und werden nicht als Nutzerentscheidungen behandelt. Der Screenshot wird aus Datenschutzgründen nicht eingebettet.

<details>
<summary>Interview: gemeinsame Anforderungen zur privaten Terminnotiz</summary>

### Runde 1 – Assistent

❓ **Q1 – Position und Gewichtung:** Die private Terminnotiz steht aktuell direkt nach Datum/Beschreibung und dadurch sehr hoch und präsent. Soll sie nach den eigentlichen Termininformationen (Beschreibung, Kalender, Wiederholung, Ort, Link) platziert werden, aber vor Beteiligten und Kommentaren bleiben, damit wichtige Terminangaben zuerst lesbar sind?

➡️ Empfehlung: ja; weiterhin direkt erreichbar, aber nicht mehr gleich nach dem Datum so dominant.

---

❓ **Q2 – Sichtbarkeit der Aktionen:** Aktuell ist „Private Notiz speichern“ dauerhaft sichtbar, auch wenn nichts geändert wurde. Sollen „Zurücksetzen“ und „Speichern“ nur erscheinen oder aktiv werden, wenn der Entwurf vom gespeicherten Notiztext abweicht?

➡️ Empfehlung: ja; keine Aktionsleiste im unveränderten Zustand, bei einer Änderung beide Aktionen anzeigen.

---

❓ **Q3 – Bedeutung von „Zurücksetzen“:** Soll „Zurücksetzen“ ausschließlich den letzten gespeicherten Notiztext wiederherstellen und keine Serveraktion ausführen?

➡️ Empfehlung: ja; das verwirft nur die aktuelle lokale Bearbeitung. „Speichern“ überträgt erst den geänderten Text.

---

❓ **Q4 – Ungespeicherte Änderungen beim Verlassen:** Soll die App vor dem Verlassen der Terminansicht oder beim Wechsel zu einem anderen Termin warnen, wenn die private Notiz geändert, aber noch nicht gespeichert ist?

➡️ Empfehlung: ja; den vorhandenen TimeLeaf-Schutz für ungespeicherte Änderungen wiederverwenden, damit Notiztext nicht versehentlich verloren geht.

---

❓ **Q5 – Umfang und bestehende Regeln:** Soll sich diese Änderung ausschließlich auf die Android-Terminübersicht beziehen, während Web, Backend-Vertrag, Privatheit, 4.000-Zeichen-Grenze und online-only Verhalten unverändert bleiben?

➡️ Empfehlung: ja; dies ist ein gezieltes UX-Feintuning, keine Änderung am Datenmodell oder an Berechtigungen.

### Runde 1 – Nutzer

- q1_position=Ja, Empfehlung übernehmen
- q2_dirty_actions=Ja, nur bei geändertem Entwurf
- q3_reset=Ja
- q4_unsaved_guard=Ja
- q5_scope=Ja
- Ergänzungen/Korrekturen: leer

### Runde 2 – Assistent

❓ **Q6 – Visuelle Präsentation:** Soll der Editor als kompakte Material-3-Sektion mit dezenter Fläche, „Private Notiz“ und dem kurzen Hinweis „Nur für dich sichtbar“ gestaltet werden? Zusätzliche große Rahmen, Linien oder doppelte Labels sollen entfallen.

➡️ Empfehlung: ja; die Notiz bleibt eindeutig erkennbar, aber weniger dominant und mit weniger visuellem Rauschen.

---

❓ **Q7 – Anordnung der Aktionen:** Sollen die beiden Aktionen direkt unter dem Eingabefeld rechtsbündig stehen: „Zurücksetzen“ als Textaktion und „Speichern“ als primäre, gefüllte Aktion; während des Speicherns beide gesperrt und eine Fortschrittsanzeige sichtbar?

➡️ Empfehlung: ja; das entspricht dem vorhandenen Settings-Muster und macht die Hauptaktion klar.

---

❓ **Q8 – Mehrzeilige Eingabe:** Soll das Feld mehrere Zeilen anzeigen, zum Beispiel ungefähr drei Anfangszeilen und dann bis zu einer begrenzten Höhe wachsen, statt wie derzeit als niedriges Einzelfeld zu wirken? Längere Inhalte würden innerhalb des Felds scrollbar bleiben.

➡️ Empfehlung: ja; eine private Terminnotiz ist freier Text, daher soll sich die Eingabe bequem lesen und bearbeiten lassen.

---

❓ **Q9 – Erfolg und Fehler beim Speichern:** Nach erfolgreichem Speichern verschwinden die Änderungsaktionen. Bei einem Fehler soll der geänderte Entwurf erhalten bleiben, die Aktionen sollen wieder verfügbar werden und die bestehende verständliche Fehlermeldung erscheinen.

➡️ Empfehlung: ja; zusätzlich darf eine kurze Erfolgsbestätigung erscheinen, aber sie ist für die Abnahme nicht zwingend. Fehler dürfen nie wie Erfolg aussehen.

---

❓ **Q10 – Optionen beim Verlassen mit ungespeichertem Text:** Soll der bestehende Schutz beim Verlassen die Wahl „Abbrechen“, „Verwerfen und verlassen“ und, wenn möglich, „Speichern und verlassen“ bieten?

➡️ Empfehlung: ja; „Abbrechen“ ist sicher und neutral, Verwerfen ist ausdrücklich benannt, Speichern bleibt der komfortable Standardpfad.

### Runde 2 – Nutzer

- q6_presentation=Ja
- q7_actions=Ja
- q8_multiline=Ja
- q9_save_feedback=Ja
- q10_leave_dialog=Ja
- Ergänzungen/Korrekturen: wunderschöne für den user funktionale UI!!!!

### Bestätigung des gemeinsamen Verständnisses – Assistent

> ## Gemeinsames Verständnis
>
> **Originalnotiz (unverändert):**
> > Private notiz vielleicht
> > verschieben? Sehr weit oben und präsent. Wenn private notiz geändert, dann
> > soll der speicher oder zurücksetzen knopf kommen. es soll app design technisch schön für den end user sein
>
> **Zusatz aus dem Interview:** Die gewünschte Oberfläche soll eine „wunderschöne für den user funktionale UI“ sein; als Referenz gilt der bereitgestellte Android-Screenshot im dunklen Design.
>
> **Bestätigter Funktionsumfang:**
> - Nur die Android-Terminübersicht wird geändert.
> - Die private Terminnotiz wird nach den Kern-Termininformationen (Datum/Beschreibung, Kalender, Wiederholung, Ort und Link) und vor Beteiligten/Aktionen/Kommentaren platziert.
> - Sie bleibt online verfügbar, nur für den aktuellen Nutzer, nur bei voller Terminsicht und auf 4.000 Zeichen begrenzt. Web und Backend-Vertrag bleiben unverändert.
> - Die Notiz wird als kompakte, dezente Material-3-Sektion gestaltet: klarer Titel, kurzer Datenschutzhinweis, keine überflüssigen Doppel-Labels oder schweren Rahmen.
> - Das Feld wird mehrzeilig, wächst nur begrenzt und scrollt intern bei längeren Inhalten.
> - „Zurücksetzen“ und „Speichern“ erscheinen nur, wenn der lokale Entwurf vom zuletzt gespeicherten Text abweicht.
> - „Zurücksetzen“ stellt lokal den zuletzt gespeicherten Text wieder her; „Speichern“ persistiert über die bestehende API.
> - Aktionen stehen unter dem Feld: Zurücksetzen als Textaktion, Speichern als primäre gefüllte Aktion; während des Speicherns sind sie gesperrt und zeigen Fortschritt.
> - Bei einem Speicherfehler bleibt der Entwurf erhalten und kann erneut gespeichert werden; Fehler werden nicht als Erfolg dargestellt.
> - Beim Verlassen mit ungespeichertem Text bietet der bestehende Unsaved-Changes-Schutz Abbrechen, Verwerfen und Verlassen sowie möglichst Speichern und Verlassen.
>
> **Abnahmekriterien:**
> - Unveränderte Notiz zeigt keine Aktionsleiste; erst eine Änderung blendet Zurücksetzen/Speichern ein.
> - Position, Layout und Aktionen sind bei Licht-/Dunkeldesign, schmaler Breite und vergrößerter Schrift verständlich und nicht abgeschnitten.
> - Gespeicherter Text, Zurücksetzen, Erfolgs-/Fehlerzustand, maximale Länge, eingeschränkte Sichtbarkeit und Offline-Verhalten werden durch gezielte Tests abgedeckt.
> - Bestehende Datenschutz- und Berechtigungsregeln sowie andere Android-/Webbereiche ändern sich nicht.

### Bestätigung – Nutzer

- confirmation=Ja, gemeinsames Verständnis bestätigt
- corrections=leer

</details>

---

Keine Veröffentlichung, Implementierung oder Schließung wurde durch dieses Interview genehmigt.
