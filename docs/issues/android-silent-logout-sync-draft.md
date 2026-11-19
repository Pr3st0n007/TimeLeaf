# Entwurf zur Prüfung: Android-Abmeldung ohne Sync-Meldung

## Review-Metadaten (nicht Teil des Issue-Bodys)

- **Zielrepository:** `Pr3st0n007/TimeLeaf` (`https://github.com/Pr3st0n007/TimeLeaf`), als **privat** verifiziert.
- **Vorgeschlagener Issue-Titel:** `Android: Bei der Abmeldung keine Meldung zur Offline-Synchronisierung anzeigen`
- **Technischer Stand:** Befunde beziehen sich auf Commit `f4a4bd74453b3963be609bab7def77f5a1efcd8b` auf `create-first-release`; vor einer Umsetzung gegen den dann aktuellen Stand prüfen.
- **Lokaler Arbeitsstand:** Der Entwurf wurde angelegt, ohne vorhandene Workspace-Änderungen zu verändern. Es wurde kein produktiver Code geändert, kein Commit erzeugt und nichts veröffentlicht.
- **Geplante Issue-Kommentare:** keine; das verfügbare Interview passt in den Issue-Body.
- **Sensitivität:** Originalnotiz und Interview enthalten keine Zugangsdaten oder personenbezogenen Daten. Das Zielrepository ist privat.

---

# Issue-Body

## Originalnotiz

> - Wenn abmeldung, dann nur
>      keine meldung, dass offline daten synchronisiert werden.

## Problem und Ziel

Beim bestätigten Abmelden versucht die Android-App derzeit, lokale Offline-Änderungen zu synchronisieren. Während dieses Versuchs schließt sie den Bestätigungsdialog und zeigt einen weiteren, nicht schließbaren Dialog mit „Offline-Änderungen werden synchronisiert …“. Der Text erscheint unabhängig davon, ob der Nutzer den eigentlichen Synchronisationsfortschritt sehen möchte.

Ziel ist, den Sicherungsversuch für lokale Änderungen beizubehalten, ohne dafür eine sichtbare Fortschrittsmeldung anzuzeigen. Der Abmeldevorgang bleibt intern geschützt, damit er nicht mehrfach ausgelöst wird und während des Wartens keine widersprüchliche Navigation startet.

Bei einer weiterhin offenen Offline-Änderung bleibt die bestehende Schutzfunktion erhalten: Die App verlangt vor dem endgültigen Abmelden eine ausdrückliche Entscheidung zwischen „Abbrechen“ und „Verwerfen und abmelden“. Die Änderung darf daher weder dazu führen, dass ausstehende Daten still verworfen werden, noch dass der Nutzer glaubt, sie seien erfolgreich übertragen worden.

## Aktuelles und gewünschtes Verhalten

**Aktuell:**

1. Der Nutzer bestätigt „Abmelden“.
2. Die App versucht, Offline-Änderungen zu synchronisieren.
3. Ein Dialog zeigt „Offline-Änderungen werden synchronisiert …“.
4. Sind anschließend keine Änderungen offen, wird abgemeldet.
5. Sind weiterhin Änderungen offen, erscheint „Nicht synchronisierte Änderungen“ mit „Abbrechen“ oder „Verwerfen und abmelden“.

**Gewünscht:**

1. Der Nutzer bestätigt „Abmelden“.
2. Die App versucht dieselbe Synchronisierung, ohne den Fortschrittsdialog oder den Text über laufende Offline-Synchronisierung anzuzeigen.
3. Mehrfachauslösung und weitere Navigation bleiben während dieses Versuchs verhindert.
4. Sind anschließend keine Änderungen offen, wird wie bisher abgemeldet.
5. Sind weiterhin Änderungen offen, erscheint weiterhin die Warnung „Nicht synchronisierte Änderungen“ mit „Abbrechen“ oder „Verwerfen und abmelden“.

## Bestätigtes Konzept und Umfang

- Die Änderung gilt nur für den Android-Abmeldeablauf. [Q1/A1]
- Lokale Offline-Änderungen werden vor der Abmeldung weiterhin synchronisiert. „Keine Meldung“ bedeutet kein sichtbarer Statusdialog und kein sichtbarer Fortschrittstext, nicht den Verzicht auf die Synchronisierung. [Q2/A2]
- Der laufende stille Abmeldevorgang bleibt gegen Mehrfachauslösung und weitere Navigation geschützt. [Q5/A5]
- Nach erfolgreicher synchroner Vorbereitung erfolgt die Abmeldung wie bisher. [Q4/A4]
- Bleiben lokale Änderungen nach dem Versuch offen, bleibt die Warnung mit „Abbrechen“ und „Verwerfen und abmelden“ bestehen. [Q3/A3]
- „Jetzt synchronisieren“ und die zugehörige Startmeldung „Synchronisierung gestartet“ sind nicht Teil dieser Änderung und bleiben unverändert. [Q6/A6]
- Web-, Backend- und Android-Sync-Semantik werden nicht erweitert. Das Issue betrifft ausschließlich die sichtbare Darstellung des bereits vorhandenen Android-Abmeldeablaufs.

## Lokale Codebefunde

Die folgenden Links sind auf den oben genannten Commit gepinnt. Sie beschreiben den geprüften Stand, nicht eine zukünftige Implementierung.

- [`SettingsScreen.kt`](https://github.com/Pr3st0n007/TimeLeaf/blob/f4a4bd74453b3963be609bab7def77f5a1efcd8b/android/app/src/main/kotlin/com/timeleaf/ui/settings/SettingsScreen.kt) schließt nach Bestätigung den ersten Dialog, setzt `logoutInProgress` und startet `prepareLogout`. Währenddessen wird ein zweiter `AlertDialog` mit `settings_sign_out_syncing` angezeigt.
- `prepareLogout` in derselben Datei versucht zuerst `syncPendingChanges`; der Fehler wird bewusst abgefangen. Anschließend prüft die Funktion alle noch ausstehenden Änderungen und liefert `READY` oder `CONFIRM_DISCARD`.
- Der Abmeldepfad übergibt `MutationQueue.flush`, `SubtaskRepository.flushPendingChanges` und danach beide `hasPendingChanges`-Prüfungen. Das Abmelden erfolgt nicht, solange `CONFIRM_DISCARD` zurückgegeben wird.
- [`MutationQueue.kt`](https://github.com/Pr3st0n007/TimeLeaf/blob/f4a4bd74453b3963be609bab7def77f5a1efcd8b/android/app/src/main/kotlin/com/timeleaf/data/sync/MutationQueue.kt) synchronisiert Kalender, Termine, Aufgaben und Benachrichtigungen und erkennt weiterhin lokale Dirty-Einträge.
- [`SubtaskRepository.kt`](https://github.com/Pr3st0n007/TimeLeaf/blob/f4a4bd74453b3963be609bab7def77f5a1efcd8b/android/app/src/main/kotlin/com/timeleaf/data/repository/SubtaskRepository.kt) behandelt ausstehende Teilaufgaben separat, damit diese bei der Abmeldung nicht übersehen werden.
- `completeLogout` beendet Foreground-Sync und aktive Synchronisierung, widerruft nach Möglichkeit die Sitzung, löscht lokal kontobezogene Daten, leert den SessionStore, aktualisiert das Agenda-Widget und navigiert zur Anmeldung.
- [`LogoutPreparationTest.kt`](https://github.com/Pr3st0n007/TimeLeaf/blob/f4a4bd74453b3963be609bab7def77f5a1efcd8b/android/app/src/test/kotlin/com/timeleaf/ui/settings/LogoutPreparationTest.kt) deckt bereits Sync-Fehler, fehlende offene Änderungen und einen Fehler bei der Pending-Prüfung ab. Es fehlt eine UI-nahe Prüfung dafür, dass der Sync-Fortschrittsdialog nicht erscheint und Schutz gegen weitere Interaktion dennoch erhalten bleibt.
- Der Text `settings_sign_out_syncing` ist in allen drei unterstützten Sprachdateien vorhanden. Unabhängig davon bleibt der separate Schlüssel `settings_sync_started` für „Jetzt synchronisieren“ bestehen.

## Bestehender Glossar-Snapshot

Quelle: unveränderter lokaler Stand von [`GLOSSARY.md`](https://github.com/Pr3st0n007/TimeLeaf/blob/f4a4bd74453b3963be609bab7def77f5a1efcd8b/GLOSSARY.md). Es wird für dieses Ziel kein neuer Fachbegriff benötigt.

> **App Synchronization (App-Synchronisierung)**:
> The process of reconciling local changes with server changes across the app's
> data. It is broader than refreshing the currently displayed calendar range.
>
> **Offline Access (Offline-Zugriff)**:
> The ability to view previously synchronized data and record changes for later
> synchronization while the server is unreachable. Offline access is distinct
> from signing in to or validating an account with the server.

Ein ADR ist nicht erforderlich: Die fachlichen Begriffe und der Datenvertrag ändern sich nicht. Es gibt keine schwer reversierbare Architekturentscheidung.

## Alternativen und Abwägungen

### A. Synchronisierung beim Abmelden vollständig entfernen

Die App könnte nach Bestätigung sofort den lokalen Zustand löschen und abmelden.

**Warum nicht gewählt:** Das würde offene Offline-Änderungen unnötig gefährden oder die bestehende Schutzwarnung umgehen. Die Notiz bezieht sich nur auf die Meldung, nicht auf den Sicherungsversuch.

### B. Meldung nur anzeigen, wenn tatsächlich offene Änderungen vorhanden sind

Die App könnte vorab prüfen, ob Dirty-Daten existieren, und den Dialog nur dann zeigen.

**Warum nicht gewählt:** Das wäre weiterhin eine sichtbare Offline-Synchronisierungsmeldung. Die bestätigte Erwartung ist, dass sie beim Abmelden überhaupt nicht erscheint.

### C. Gewählter Ansatz: still synchronisieren, sichtbar geschützt bleiben

Der bestehende Ablauf wird beibehalten, der Fortschrittsdialog entfällt. Die laufende Aktion wird intern als Abmeldevorgang behandelt; Mehrfachauslösung und Navigation bleiben bis zum Ergebnis ausgeschlossen. Bei offenen Änderungen wird anschließend die vorhandene explizite Verwerfen-Warnung angezeigt.

## Annahmen und offene technische Fragen

- Die stille Zeit soll für den Nutzer keine interaktive Lücke erzeugen: Abmelden darf nicht mehrfach gestartet werden und Navigation darf nicht in einen halb abgeschlossenen Zustand führen.
- Die bestehende Warnung über noch offene Änderungen ist Teil des Sicherheitsverhaltens und darf nicht durch einen allgemeinen Fehlerdialog ersetzt werden.
- Falls die lokale Pending-Prüfung selbst fehlschlägt, bleibt der bisherige fail-safe Ansatz erhalten: Die App behandelt den Zustand konservativ als offen und verlangt eine explizite Verwerfen-Entscheidung.
- Ob ein künftig hinzugefügter visueller Ladezustand verwendet wird, ist nicht Teil dieses Issues. Für diesen Umfang darf beim Abmelden kein Text oder Dialog mit der Aussage erscheinen, dass Offline-Daten synchronisiert werden.
- Die genaue Compose-/State-Struktur zur unsichtbaren Sperre wird in der unabhängigen Entwicklerprüfung festgelegt.

## Verifizierbare Abnahmekriterien

- [ ] Nach „Abmelden“ und Bestätigung wird kein Dialog und kein Text „Offline-Änderungen werden synchronisiert …“ beziehungsweise eine entsprechende englische oder spanische Form angezeigt.
- [ ] Die Synchronisierung der vorhandenen lokalen Offline-Änderungen wird vor dem Abmelden weiterhin versucht.
- [ ] Die Prüfung umfasst mindestens Kalender, Termine, Aufgaben, Benachrichtigungsänderungen und Teilaufgaben, soweit sie von der bestehenden Logout-Vorbereitung abgedeckt werden.
- [ ] Während des stillen Versuchs kann „Abmelden“ nicht erneut ausgelöst werden und eine weitere Navigation wird nicht zugelassen.
- [ ] Ist die stille Synchronisierung erfolgreich und bleiben keine Änderungen offen, folgt derselbe Abmeldeabschluss wie bisher: Sitzung beenden, lokalkontobezogene Daten löschen und zur Anmeldung navigieren.
- [ ] Bleiben nach dem stillen Versuch Änderungen offen, erscheint weiterhin die Meldung „Nicht synchronisierte Änderungen“.
- [ ] Bei dieser Warnung behält „Abbrechen“ die Sitzung und die offenen lokalen Änderungen; „Verwerfen und abmelden“ führt den bestehenden expliziten Abmeldeabschluss aus.
- [ ] Ein Fehler beim Synchronisieren oder bei der Pending-Prüfung führt nicht zu stiller Datenverwerfung.
- [ ] „Jetzt synchronisieren“ und seine Meldung „Synchronisierung gestartet“ bleiben unverändert.
- [ ] Web und Backend werden durch dieses Issue nicht geändert.
- [ ] Bestehende Tests für `prepareLogout` bleiben grün; eine UI-nahe Prüfung verhindert die Rückkehr des Sync-Meldungsdialogs und belegt die Interaktionssperre.

## Prüfplan

1. Den Android-UI-Zustand des Abmeldevorgangs testen: Nach der Bestätigung ist kein Element mit Sync-Meldung sichtbar; Buttons und Navigation werden während des laufenden Versuchs nicht erneut bedient.
2. Den reinen Vorbereitungsablauf weiterhin mit einem Fehler bei der Synchronisierung, offenen Änderungen, erfolglosem Pending-Lookup und erfolgreicher Vorbereitung testen.
3. Den sichtbaren Warnpfad testen: Nach offenen Änderungen erscheinen Titel, Text und beide Entscheidungen weiterhin; „Abbrechen“ lässt die Sitzung bestehen.
4. Den Erfolgsweg testen: Nach erfolgreichem Flush und leerer Pending-Prüfung wird die Abmeldung abgeschlossen.
5. Den manuellen Sync-Einstieg testen, damit „Jetzt synchronisieren“ und seine bestehende Startmeldung unverändert bleiben.
6. Betroffene Android-Unit-Tests und Rendering-/Compose-Tests ausführen. Zusätzlich `:app:lintDebug` gemäß der Android-CI-Konvention berücksichtigen.

## Vollständiges verfügbares Interviewprotokoll

Die Originalnotiz und die nachfolgenden sichtbaren Fragen und Antworten stammen vollständig aus dieser Unterhaltung. Leere Ergänzungsfelder bleiben leer. Es fehlen keine sichtbaren Antworten.

<details>
<summary>Interviewfragen und Antworten</summary>

### Runde 1

**Assistent:**

Originalnotiz (unverändert): „- Wenn abmeldung, dann nur
     keine meldung, dass offline daten synchronisiert werden.“

Runde 1 – bitte antworte zu jedem Punkt mit Ja/Nein oder ergänzend. Eine „Ja“-Antwort akzeptiert jeweils meine Empfehlung.

❓ **Q1 – Geltungsbereich Plattform**: Soll diese Änderung ausschließlich den Android-Abmeldeablauf betreffen? Web besitzt aktuell keine lokale Offline-Änderungsqueue und zeigt keine entsprechende Meldung.

➡️ Empfehlung: Ja.

❓ **Q2 – Bedeutung von „keine Meldung“**: Soll beim Abmelden weiterhin zuerst versucht werden, ausstehende Offline-Änderungen zu synchronisieren – nur ohne sichtbare „Synchronisierung läuft“-Meldung beziehungsweise Fortschrittsdialog?

➡️ Empfehlung: Ja.

❓ **Q3 – Warnung bei weiterhin offenen Änderungen**: Falls die stille Synchronisierung fehlschlägt und lokale Änderungen weiterhin ausstehen, soll die bestehende Warnung „Nicht synchronisierte Änderungen“ mit „Abbrechen“ oder „Verwerfen und abmelden“ weiterhin erscheinen? So wird unbemerkter Datenverlust verhindert.

➡️ Empfehlung: Ja.

❓ **Q4 – Abmeldeverhalten bei Erfolg**: Soll die Abmeldung nach einem erfolgreichen stillen Synchronisationsversuch wie bisher erfolgen, lediglich ohne die Fortschrittsanzeige?

➡️ Empfehlung: Ja.

Ergänzung / Korrektur: Falls ein Punkt anders gemeint ist oder es eine konkrete konkrete Bedienfolge gibt: bitte hier erklären (inklusive erwartetes versus unerwünschtes Verhalten).

**Nutzer:**

- Q1_Plattform=`Ja`
- Q2_Wortlaut=`Ja`
- Q3_Warnung=`Ja`
- Q4_Ablauf=`Ja`
- Ergaenzung: *(leer)*

### Runde 2

**Assistent:**

Runde 2 – die Hauptbedeutung ist bestätigt. Die offenen Punkte betreffen nur die Bedienung während des stillen Ablaufs und den Ausschluss anderer Sync-Oberflächen.

❓ **Q5 – Bedienbarkeit während des stillen Abmeldevorgangs**: Während die im Hintergrund laufende Synchronisierung noch auf ihr Ergebnis wartet, soll die Abmeldeaktion gegen Mehrfachauslösung geschützt bleiben und weitere Navigation bis zum Ende verhindert werden? Es gäbe dafür keinen sichtbaren Synchronisierungstext.

➡️ Empfehlung: Ja.

❓ **Q6 – Manuelles „Jetzt synchronisieren“**: Soll der separate Menüpunkt „Jetzt synchronisieren“ in den Einstellungen sowie seine bestehende Startmeldung unverändert bleiben; die Änderung gilt nur für die Abmeldung?

➡️ Empfehlung: Ja.

Ergänzung / Korrektur: Bitte hier eine andere gewünschte Bedienfolge oder besondere Randfälle ergänzen.

**Nutzer:**

- Q5_Wartezeit=`Ja`
- Q6_SyncNow=`Ja`
- Ergaenzung: *(leer)*

### Runde 3

**Assistent:**

Gemeinsames Verständnis zur Originalnotiz:

- Geltungsbereich: nur Android.
- Beim bestätigten Abmelden wird weiterhin versucht, lokale Offline-Änderungen zu synchronisieren.
- Der bestehende Fortschrittsdialog/Text „Offline-Änderungen werden synchronisiert …“ wird nicht angezeigt.
- Während des stillen Versuchs bleibt die Abmeldung gegen Mehrfachauslösung und die UI gegen weitere Navigation geschützt.
- Bei Erfolg erfolgt die Abmeldung wie bisher.
- Bleiben lokale Änderungen unsynchronisiert, erscheint weiterhin die Warnung mit „Abbrechen“ und „Verwerfen und abmelden“; kein stilles Verwerfen und kein Datenverlust.
- Der separate Menüpunkt „Jetzt synchronisieren“ und seine Meldung bleiben unverändert.
- Dieser Interview-Schritt ändert noch keinen Code, veröffentlicht nichts und gibt keine Implementierungsfreigabe.

❓ **Ist dieses gemeinsame Verständnis vollständig und korrekt?**

**Nutzer:**

- Bestaetigung=`Ja, vollständig und korrekt`
- Korrekturen: *(leer)*

</details>

## Veröffentlichungshinweis

Das Zielrepository ist **privat** (`Pr3st0n007/TimeLeaf`). Es sind keine sensiblen Inhalte oder Anhänge eingeplant. Die Freigabe zur Veröffentlichung dieses Entwurfs erteilt weder eine Implementierungsfreigabe noch eine Freigabe zum Schließen des späteren Issues.
