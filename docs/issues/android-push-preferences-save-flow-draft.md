# Android: Push-Benachrichtigungen in eigenes Speichermenü auslagern

## Veröffentlichungsfreigabe, Ziel und Datenschutz

**Entwurf. Noch keine Veröffentlichungs-, Implementierungs- oder
Abschlussfreigabe.**

Vorgesehenes Zielrepository: `Pr3st0n007/TimeLeaf`. Die Sichtbarkeit des
Repositorys muss vor der Veröffentlichung erneut geprüft und ausdrücklich
bestätigt werden.

Zur Originalnotiz wurde ein Screenshot der Android-Einstellungsseite
bereitgestellt. Er zeigt den Hauptbereich „Push-Benachrichtigungen“, sieben
Schalter, die Statusleiste und die untere App-Navigation. Keine Person,
Kalender, E-Mail-Adresse oder interne URL ist darauf lesbar. Der Nutzer hat den
Screenshot für die Issue-Veröffentlichung ausdrücklich freigegeben; er wird
nur als visueller Anhang veröffentlicht und nicht in den Text transkribiert.

## Originalnotiz

> Ich lege einen schalter um, direkt bildschirm gesperrt, bis änderungen
> gespeichert sind. Eigenes menü für push benachrichtigungen und dann selbe
> speicherlogik, wie bei anderen menüs auch. Erst wenn der user es bestatögit
> nicht automatisch

## Problem und Ziel

In den Android-Einstellungen stehen die sieben Push-Kategorien derzeit direkt
auf der Einstellungs-Startseite. Wird ein Schalter umgelegt, startet sofort ein
Server-Request und alle Push-Schalter sind bis zum Abschluss dieses Requests
deaktiviert. Der Nutzer wird dadurch während einer noch nicht ausdrücklich
bestätigten Einzeländerung kurz gesperrt; mehrere Kategorien können nicht als
zusammenhängender Entwurf bearbeitet werden.

Zusätzlich lädt und speichert der bestehende Bildschirm die Push-Präferenzen
selbst, obwohl die Einstellungs-Startseite sonst vor allem zu Untermenüs
navigiert. Dadurch weicht der Ablauf von anderen Einstellungen wie Profil,
Darstellung und Kalenderdetails ab, die mit Entwurf, Speichern/Verwerfen und
einem Schutz beim Verlassen arbeiten.

Ziel ist ein eigener Android-Unterbildschirm „Push-Benachrichtigungen“. Das
Umschalten eines vorhandenen Kategorie-Schalters ändert ausschließlich den
lokalen Entwurf. Erst „Änderungen speichern“ persistiert den vollständigen
aktuellen Entwurf. Der Bildschirm bleibt während des Bearbeitens bedienbar und
wird erst während des bestätigten Speicherns kurz gesperrt. Speichern,
Verwerfen, Zurück und erneute Versuche folgen derselben Logik wie die anderen
Einstellungs-Untermenüs.

### Aktuelles und gewünschtes Verhalten

**Aktuell:**

1. Einstellungen öffnen.
2. Einen Push-Kategorieschalter antippen.
3. Der Request startet automatisch.
4. Alle Push-Schalter sind bis zur Antwort deaktiviert.
5. Bei Erfolg bleibt der neue Wert, bei Fehler wird der alte Wert
   wiederhergestellt.

**Gewünscht:**

1. Einstellungen → „Push-Benachrichtigungen“ öffnen.
2. Einen oder mehrere Schalter bearbeiten; noch kein Request und keine Sperre.
3. „Verwerfen“ setzt den Entwurf zurück oder „Änderungen speichern“ startet
   genau einen Request.
4. Nur während dieses bestätigten Speicherns sind die Steuerelemente
   deaktiviert.
5. Erfolg übernimmt den gespeicherten Serverstand. Fehler erhält den Entwurf,
   zeigt verständliches Feedback und erlaubt erneutes Speichern.

## Bestätigtes Konzept

- **Plattform:** Nur Android. Web und Backend-Semantik bleiben unverändert.
  [Q12/A12, finale Bestätigung]
- **Ort:** Eigener Navigationspunkt „Push-Benachrichtigungen“ auf der
  Einstellungs-Startseite; dort liegen die vorhandenen sieben Kategorien.
  [Q1/A1]
- **Entwurf:** Schalteränderungen sind lokale, ungespeicherte Änderungen.
  Mehrere Kategorien können gleichzeitig geändert werden. [Q2/A2]
- **Explizite Bestätigung:** Keine automatische Persistenz nach dem Umschalten.
  Der Request beginnt erst über „Änderungen speichern“. [Q2/A2, Q3/A3, Q7/A7]
- **Schreibschutz während des Requests:** Nur nach explizitem Speichern wird
  die Bedienung bis zum Abschluss des Requests gesperrt. [Q3/A3]
- **Verwerfen:** Der Entwurf kann auf den zuletzt erfolgreich gespeicherten
  Stand zurückgesetzt werden. [Q2/A2]
- **Verlassen mit Entwurf:** Beim Zurückgehen werden dieselben Optionen wie bei
  anderen Einstellungs-Untermenüs angeboten: „Speichern und verlassen“,
  „Ohne Speichern verlassen“ und „Weiter bearbeiten“. [Q4/A4]
- **Fehler:** Der gewünschte Entwurf bleibt sichtbar und speicherbar. Er wird
  nicht still auf den alten Stand zurückgesetzt. [Q5/A5]
- **Navigation während des Speicherns:** Sie wird vorgemerkt. Ein erfolgreicher
  Request führt anschließend aus dem Bildschirm heraus; ein Fehler bleibt mit
  erhaltenem Entwurf. [Q8/A8, Q10/A10]
- **Vorgemerktes Verlassen abbrechen:** „Hier bleiben“ entfernt nur die
  vorgemerkte Navigation und bricht den laufenden Speichervorgang nicht ab.
  [Q9/A9]
- **Kein Loop oder permanenter Lock:** Mehrfaches Zurück oder ein fehlgeschlagener
  Speicherversuch darf weder Navigation noch Speichern erneut in einer Schleife
  auslösen. Jede Request-Fehler-/Timeout-Behandlung beendet den Busy-Zustand
  und erlaubt einen erneuten Versuch. [Q5/A5, Q10/A10, Q13/A13]
- **Ladezustand:** Vor erfolgreichem Laden gibt es keinen bearbeitbaren Entwurf.
  Ladefehler bieten Wiederholen; Zurück mit unverändertem Zustand navigiert
  sofort. [Q11/A11]
- **Unveränderter In-App-Verlauf:** Push-Präferenzen steuern nur die
  Push-Zustellung. Benachrichtigungen verbleiben unabhängig davon im
  Benachrichtigungs-Posteingang. [Q6/A6, Q11/A11]

## Umfang und Ausschlüsse

Im Umfang:

- Android-Navigationsroute für Push-Benachrichtigungspräferenzen.
- Verschieben der sieben vorhandenen Kategorien in den neuen Unterbildschirm.
- Lokaler Entwurf mit gespeicherter Baseline.
- Sticky-Leiste „Verwerfen / Änderungen speichern“.
- Bestehender Unsaved-Changes-Guard inklusive „Speichern und verlassen“,
  vorgemerktes Verlassen, Abbrechen des Verlassens und Fehlerfall.
- Laden, Speichern, Fehler, Wiederholen und Timeout-/Busy-State-Freigabe.
- Verwandte Android-Compose-Tests und Ressourcen in Englisch, Deutsch und
  Spanisch.

Außerhalb des Umfangs:

- Neue Benachrichtigungskategorien oder Änderungen am Backend-DTO/API-Vertrag.
- Web- oder Backend-Implementierung der Präferenzen.
- Android-Systembenachrichtigungsberechtigung, Gerätekanäle oder
  Betriebssystem-Einstellungen.
- Änderung am Erzeugen oder Speichern von Benachrichtigungen im In-App-Verlauf.
- Offline-Queue oder lokales Speichern unbestätigter Serverpräferenzen.
- Neue Push-/UnifiedPush-Registrierung oder Distributor-Auswahl.

Diese Bestätigung und eine spätere Veröffentlichung sind weder
Implementierungs- noch Abschlussfreigabe.

## Lokale Codebefunde

Stand: lokaler Arbeitsbereich untersucht; die folgenden Punkte sind Momentaufnahmen
und nicht als veröffentlichter Hauptbranch behauptet. Bereits vorhandene
Arbeitsbereichsänderungen werden nicht als Teil dieses Vorschlags betrachtet.

- `SettingsScreen.kt` lädt `getNotificationPreferences()` beim Öffnen der
  Hauptseite. Die sieben Schalter liegen dort direkt in einer `SettingsSection`.
- `savePushPreferences(...)` setzt den neuen Wert optimistisch, startet sofort
  `saveNotificationPreferences(...)` und sperrt alle Kategorie-Schalter über
  `pushPreferencesSaving`. Fehler setzt den vorherigen Wert wieder ein.
- `NotificationPreferenceRow(...)` ist ein nur hier verwendeter eigener
  Schalter-Zeilen-Wrapper; `SettingsSwitchRow` bietet bereits die allgemeine
  Einstellungsvariante.
- `AppearanceScreen.kt` demonstriert den vorhandenen Entwurf-/Baseline-Ansatz,
  `OperationRunner`, den Unsaved-Changes-Guard und `SettingsSaveBar`.
- `SettingsSaveBar(...)` zeigt ausschließlich bei ungespeicherten Änderungen
  „Verwerfen“ und „Änderungen speichern“ und deaktiviert den Save-Button während
  eines aktiven Requests.
- `UnsavedChangesGuard` unterstützt „Speichern und verlassen“, vorgemerkte
  Navigation, Abbruch mit „Hier bleiben“ sowie das Stehenbleiben bei Fehler.
- `UnsavedChangesGuardTest` prüft bereits erfolgreichen Save-and-leave-Fluss,
  fehlgeschlagenes Speichern mit erhaltenem Entwurf, Abbrechen einer
  vorgemerkten Navigation, sehr kurz abgeschlossene Saves und keine doppelte
  Navigation.
- `ApiClient.kt` hat bereits einen einzigen DTO-Request
  `saveNotificationPreferences(NotificationPreferencesDto)`, sodass alle
  sieben vorhandenen Push-Kategorien als zusammengehöriger Request gespeichert
  werden können.
- `MainActivity.kt` definiert die vorhandenen Settings-Unterroutes und den
  Navigationsgraph; für den neuen Unterbildschirm ist eine zusätzliche
  `Screen`-Route und `composable`-Regel erforderlich.
- Die englischen, deutschen und spanischen String-Dateien enthalten bereits
  Titel, Beschreibung, Kategorien, Erfolgs- und Fehlermeldungen für
  Push-Präferenzen. Ein eigener Navigationsuntertitel und gegebenenfalls
  spezifisches Retry-/Ladeverhalten müssen auf identische Schlüsselsätze
  geprüft oder ergänzt werden.

## Alternativen und Abwägungen

1. **Eigener Bildschirm mit bestätigtem Batch-Save (empfohlen):** Passt zur
   bestehenden Settings-Struktur, ermöglicht mehrere Änderungen vor einer
   Netzwerkoperation und verhindert „Sperre bei jedem Schalter“. Der Nutzer
   kann Änderungen konsistent prüfen und verwerfen.
2. **Sofortspeichern auf der Startseite beibehalten, aber besser laden:** Die
   kurze Sperre und automatische Persistenz bleiben bestehen und verletzen die
   ausdrücklich bestätigte UX-Anforderung.
3. **Debounce/automatisches Speichern nach kurzer Verzögerung:** Weniger direkte
   Requests, aber weiterhin keine explizite Bestätigung und schwieriger
   nachvollziehbarer Save-/Fehlerzeitpunkt.
4. **Lokal sofort speichern und später synchronisieren:** Bedarf zusätzlicher
   Queue-, Konflikt- und Offline-Semantik, die nicht bestätigt ist, und könnte
   einen serverseitig noch nicht gespeicherten Wert als Erfolg darstellen.
5. **Alle Schalter nach einem Antippen weiterhin sperren:** Verhindert mehrere
   schnelle Änderungen und erhält genau das aktuelle Problem statt es zu lösen.

## Annahmen, Risiken und offene Punkte

- Ein gespeicherter Serverwert ist die Baseline. Der Entwurf wird nicht zwischen
  App-Prozess-Neustarts oder Seitenwechseln persistiert, weil unbestätigte
  Änderungen Teil des temporären Formularzustands sind.
- Der bestehende API-Request speichert das vollständige
  `NotificationPreferencesDto`; es gibt keinen bestätigten Bedarf an
  Teilupdates pro Kategorie.
- Der bestehende HTTP-Client muss einen vollständigen Fehler oder Timeout
  liefern, damit `OperationRunner` den Busy-Zustand beendet. Falls die
  vorhandene Konfiguration keinen begrenzten Timeout garantiert, ist dieser
  Punkt während der unabhängigen Entwicklerprüfung explizit zu verifizieren;
  eine andere Timeout-Policy gehört nicht automatisch in diesen Issue.
- „Sperren“ bedeutet Bedienung des Screens über die Einstellungssteuerung
  während des laufenden bestätigten Requests; nicht das Sperren des gesamten
  Android-Geräts.
- Ein ADR ist nicht erforderlich: Der Ablauf nutzt bereits vorhandene
  Settings-Komponenten und das vorhandene Guard-/Save-Muster. Es wird keine
  neue, schwer reversible Systementscheidung eingeführt.

## Verifizierbare Abnahmekriterien

- [ ] Die Einstellungs-Startseite zeigt unter „Push-Benachrichtigungen“ einen
  Navigationspunkt und nicht mehr sieben direkt bearbeitbare Schalter.
- [ ] Der neue Unterbildschirm zeigt alle sieben vorhandenen Kategorien.
- [ ] Das Umschalten eines oder mehrerer Schalter startet keinen API-Request.
- [ ] Vor der Änderung der Baseline ist keine Save-Leiste sichtbar.
- [ ] Nach mindestens einer Änderung erscheinen „Verwerfen“ und
  „Änderungen speichern“ in der unteren Settings-Leiste.
- [ ] „Verwerfen“ stellt den zuletzt gespeicherten Serverstand wieder her und
  lässt den Bildschirm sauber/ohne Save-Leiste zurück.
- [ ] „Änderungen speichern“ startet den Präferenz-Request erst nach dem
  expliziten Tap und persistiert den gesamten aktuellen Entwurf.
- [ ] Während des bestätigten Speicherns sind die Schalter und Save-Leiste
  gegen Mehrfachauslösung gesichert; vor dem Speichern bleiben sie bedienbar.
- [ ] Ein erfolgreicher Save entfernt den Dirty-Zustand; beim erneuten Öffnen
  wird der gespeicherte Serverstand angezeigt.
- [ ] Zurück mit Dirty-Zustand zeigt „Änderungen speichern?“, „Speichern und
  verlassen“, „Ohne Speichern verlassen“ und „Weiter bearbeiten“.
- [ ] „Speichern und verlassen“ navigiert erst nach erfolgreicher Antwort und
  führt bei Fehler nicht erneut in einen Navigations-/Speicherloop.
- [ ] Bei Navigation während eines laufenden Saves wird das Verlassen vorgemerkt,
  nach Erfolg ausgeführt und mit „Hier bleiben“ abgebrochen, ohne den Request
  selbst erneut zu starten oder zu stoppen.
- [ ] Ein Netzwerkfehler oder Timeout beendet den Busy-Zustand, erhält den
  gewünschten Entwurf, zeigt Fehlerfeedback und erlaubt einen neuen Save.
- [ ] Ein Ladefehler bietet Wiederholen; ein unveränderter Bildschirm kann sofort
  verlassen werden.
- [ ] Die In-App-Benachrichtigungsliste und Push-Registrierung verhalten sich
  unverändert, auch wenn einzelne Push-Kategorien ausgeschaltet sind.
- [ ] Englisch, Deutsch und Spanisch verwenden vollständige, konsistente
  Schlüsselsätze; Android-Lokalisierungstests bestätigen identische Key-Sets.

## Prüfplan

1. Unit-/Guard-Prüfung des genutzten `UnsavedChangesGuard` beibehalten; gezielt
   Save-and-leave-Erfolg, Fehler, Abbrechen eines vorgemerkten Verlassens und
   wiederholte Leave-Anfragen abdecken.
2. Compose-Rendering-Test für die Einstellungs-Startseite ergänzen: Push-Zeile
   navigiert, direkte Kategorie-Schalter sind nicht mehr vorhanden.
3. Compose-Tests für den neuen Unterbildschirm ergänzen:
   - Umschalten erzeugt Dirty-Zustand, aber keinen API-Aufruf.
   - Mehrere Änderungen werden mit einem Save-Request gesendet.
   - Verwerfen stellt Baseline wieder her.
   - Save-Buttons und Schalter sind während eines Requests deaktiviert.
   - Erfolg, Fehler, Retry und Ladefehler sind sichtbar und korrekt.
4. Navigations-/Guard-Tests für Zurück mit Entwurf, Speichern-und-verlassen,
   Fehler beim Verlassen und Abbrechen während laufendem Save ergänzen.
5. API/Repository-Test mit verzögerter Antwort bzw. kontrolliertem Fehler
   überprüfen, dass Busy-Zustand und Entwurf nach Abschluss korrekt sind.
6. Die vorhandenen deutschen, englischen und spanischen Ressourcen und Tests
   ausführen; Accessibility-/Semantik-Bezeichner der Schalter verifizieren.
7. Betroffene Android-Prüfungen ausführen:
   `:app:testDebugUnitTest :app:lintDebug :app:compileDebugKotlin`; bei lokal
   verfügbarer Android-Umgebung zusätzlich Geräteprüfung von Speichern,
   Zurück-Navigation, Offline-/Timeout-Fall und erneutem Öffnen.
8. Manuelle echte Serverprüfung dokumentieren oder ausdrücklich als
   nicht verifiziert ausweisen, falls kein Gerät/Backend verfügbar ist.

## Glossar- und ADR-Snapshot

Lokaler, noch uncommitteter/unveröffentlichter Glossarzusatz:

> **Push Notification Preference (Push-Benachrichtigungspräferenz)**:
> A category-specific, user-specific decision about whether a notification may
> be delivered as a push notification. It does not remove the notification from
> the in-app notification history.

Bestehender lokaler Glossarbegriff als Referenz:

> **Notification (Benachrichtigung)**:
> A user-specific message about an activity or an upcoming event, independent
> of how it is delivered.

> **Notification Inbox (Benachrichtigungs-Posteingang)**:
> The in-app collection of a user's notifications, where each notification can
> be reviewed and marked read or unread.

Die Datei `GLOSSARY.md` enthält den neuen Begriff nur lokal. Eine veröffentlichte
Repository-URL ist deshalb in diesem Entwurf nicht behauptet.

Kein ADR ist vorgeschlagen. Die Lösung verwendet vorhandene Settings-,
Entwurfs- und Guard-Muster und trifft keine neue schwer reversible
Architekturentscheidung.

## Geplante zusätzliche Issue-Kommentare

Kein zusätzlicher Textkommentar ist erforderlich. Der vollständige verfügbare
Interviewverlauf passt voraussichtlich in den Issue-Body. Der vom Nutzer
freigegebene Screenshot wird bei der Veröffentlichung als visueller Anhang
hinzugefügt.

## Vollständiges verfügbares Interviewprotokoll

Die nachfolgenden Fragen und Antworten stammen aus der sichtbaren Unterhaltung
und werden in Reihenfolge wiedergegeben. Strukturierte Feldwerte werden
wortgetreu zitiert; weder fehlende Freitexte noch spätere Werte werden
hinzugedacht.

<details>
<summary>Interview: Originalnotiz, Q1–Q13 und Bestätigung des gemeinsamen Verständnisses</summary>

### Nutzer: Originalnotiz

„Ich lege einen schalter um, direkt bildschirm gesperrt, bis änderungen
gespeichert sind. Eigenes menü für push benachrichtigungen und dann selbe
speicherlogik, wie bei anderen menüs auch. Erst wenn der user es bestatögit
nicht automatisch“

### Assistent: Runde 1

❓ **Q1 — Eigener Einstellungsbereich**

Soll „Push-Benachrichtigungen“ auf der Einstellungs-Startseite als eigener
Navigationspunkt erscheinen und die sieben Schalter auf einen eigenen
Unterbildschirm ziehen? Empfohlen: Ja.

❓ **Q2 — Entwurf statt Sofortspeichern**

Sollen Schalteränderungen nur als Entwurf gelten, mehrere Schalter vor dem
Speichern änderbar sein und erst über eine untere Leiste „Verwerfen /
Änderungen speichern“ bestätigt oder verworfen werden? Empfohlen: Ja.

❓ **Q3 — Keine sofortige Sperre beim Umschalten**

Soll ein Schalter nach dem Antippen nicht mehr den Bildschirm bis zum
Sofortspeichern sperren; nur während des expliziten Speichervorgangs sollen
die Steuerelemente kurz deaktiviert sein? Empfohlen: Ja.

❓ **Q4 — Verlassen mit ungespeicherten Änderungen**

Soll beim Zurückgehen mit Änderungen derselbe Schutz wie bei anderen
Einstellungsmenüs gelten: „Änderungen speichern?“, „Speichern und verlassen“,
„Ohne Speichern verlassen“, „Weiter bearbeiten“? Empfohlen: Ja.

❓ **Q5 — Fehler beim Speichern**

Soll bei einem fehlgeschlagenen Speichern der gewünschte Entwurf sichtbar und
erhalten bleiben, damit der Nutzer erneut speichern kann, statt den Schalter
automatisch auf den vorherigen Wert zurückzusetzen? Empfohlen: Ja.

❓ **Q6 — Umfang und Ausschlüsse**

Soll dieses Thema nur die vorhandenen sieben Push-Kategorien und deren
Android-Einstellungsfluss abdecken; also keine Android-Systemberechtigung,
keine neuen Kategorien und keine Änderung des In-App-Benachrichtigungsverlaufs?
Empfohlen: Ja.

❓ **Q7 — Beobachtete Ausgangssituation / Korrektur**

Passt das Problem so: „Aktuell springt/bleibt ein Schalter im Zielzustand,
und die Bedienung ist kurz gesperrt, obwohl noch keine bewusste Bestätigung
erfolgt ist.“ Was ist daran zu korrigieren?

### Nutzer: Antwort zu Q1–Q7

„separate_menu=ja, draft_save=true, no_auto_lock=true, leave_behavior=true,
failure_behavior=ja, aber sicherstellen, dass kein loop gebaut wird. änderungen
versuchen zu speichern, kein verlassen mehr möglich weil gerade gespeichert wird
(war schon mal ein Bug), scope=ja, acceptance_note=Genau so; die Sperre und das
Speichern soll es erst nach ausdrücklicher Bestätigung geben.“

### Assistent: Runde 2

❓ **Q8 — Zurück während des Speicherns**

Wenn der Nutzer während eines laufenden, explizit gestarteten Speicherns Zurück
drückt oder navigiert: Soll die Navigation vorgemerkt werden, nach erfolgreichem
Speichern automatisch erfolgen und nach einem Fehler auf dem Bildschirm bleiben?
Empfohlen: Ja.

❓ **Q9 — Vorgemerktes Verlassen abbrechen**

Soll der Nutzer während des laufenden Speicherns über „Hier bleiben“ eine
bereits vorgemerkte Navigation abbrechen können, ohne das Speichern selbst
abzubrechen? Empfohlen: Ja.

❓ **Q10 — Speichern und verlassen schlägt fehl**

Soll bei „Speichern und verlassen“ im Fehlerfall der Entwurf erhalten bleiben,
eine Fehlermeldung erscheinen und keine erneute Navigation oder Endlosschleife
ausgelöst werden? Empfohlen: Ja.

❓ **Q11 — Laden und saubere Navigation**

Sind die Regeln korrekt: Vor dem Laden gibt es keinen Entwurf; bei Ladefehlern
ist nur ein Wiederholen möglich; bei unverändertem Zustand navigiert Zurück
sofort? Empfohlen: Ja.

❓ **Q12 — Plattformumfang**

Soll die Änderung ausschließlich die Android-App betreffen? Web-UI und
Backend-Verhalten der bereits vorhandenen Präferenzen bleiben unverändert.
Empfohlen: Ja.

❓ **Q13 — Endloser Speichervorgang vermeiden**

Welche Verhaltensgrenze soll gelten, wenn eine Serverantwort ungewöhnlich lange
ausbleibt?

### Nutzer: Antwort zu Q8–Q13

„leave_during_save=true, cancel_pending_leave=true, failed_leave=true,
loading_and_cleanup=true, platform_scope=true, request_timeout_note=Der Vorgang
darf nicht unbegrenzt gesperrt bleiben; die bestehende
Netzwerk-Timeout-/Fehlerbehandlung muss den Entwurf freigeben und erneut
speichern lassen.“

### Assistent: Bestätigung des gemeinsamen Verständnisses

• Android-Einstellungen enthalten einen Navigationspunkt
„Push-Benachrichtigungen“.
• Die vorhandenen sieben Kategorien liegen auf einem eigenen Unterbildschirm.
• Umschalten erstellt nur einen Entwurf; mehrere Änderungen sind gleichzeitig
  möglich und erscheinen in einer Sticky-Leiste „Verwerfen / Änderungen
  speichern“.
• Kein automatisches Speichern und keine Sperre unmittelbar nach dem
  Umschalten. Nur während des bestätigten Speicherns sind Steuerelemente
  deaktiviert.
• Zurück mit Entwurf zeigt dieselbe Guard-Logik wie andere Einstellungsmenüs:
  Speichern und verlassen / Ohne Speichern verlassen / Weiter bearbeiten.
• Navigation während des Speicherns wird vorgemerkt: Erfolg verlässt, Fehler
  bleibt mit Entwurf und Fehlermeldung. „Hier bleiben“ bricht nur die vorgemerkte
  Navigation ab. Kein Loop und kein dauerhaft blockierter Bildschirm.
• Timeout/Netzwerkfehler beendet den Busy-Zustand; erneutes Speichern ist
  möglich.
• Vor dem Laden gibt es keinen Entwurf; bei Ladefehlern gibt es Wiederholen;
  ohne Änderungen verlässt Zurück sofort.
• Scope: Android, vorhandene sieben Kategorien, bestehendes API. Keine Änderung
  an Web, Backend-Semantik, Android-Berechtigungsdialog, Kategorien oder
  In-App-Verlauf.

Vorgeschlagener Glossarbegriff: „Push-Benachrichtigungspräferenz (Push
Notification Preference)“ = kategorienbezogene, benutzerspezifische
Entscheidung, ob eine Benachrichtigung als Push-Mitteilung zugestellt werden
darf; sie beeinflusst nicht den In-App-Verlauf der Benachrichtigung.

Abnahme: (1) Umschalten startet keinen Request, (2) Server-Request erst nach
„Änderungen speichern“, (3) Zurück schützt Entwürfe, (4) Speichern-und-verlassen
endet nicht in einem Loop, (5) Fehlermeldung erhält Entwurf, (6) erfolgreiche
Speicherstände werden beim erneuten Öffnen angezeigt, (7) DE/EN/ES vollständig.

### Nutzer: Bestätigung

„confirmation=true, corrections=“

</details>
