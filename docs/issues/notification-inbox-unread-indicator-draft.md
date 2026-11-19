# Issue-Entwurf: Ungelesene Benachrichtigungen an Inbox/Glocke signalisieren

> **Status:** Lokaler Entwurf, nicht veröffentlicht.
> **Ziel-Repository:** `Pr3st0n007/TimeLeaf`
> **Repository-Sichtbarkeit:** **Private**
> **Sensible Informationen:** Keine personenbezogenen Daten oder Zugangsdaten. Der
> Interviewverlauf enthält mehrere widersprüchliche Scope-Antworten und deren spätere
> Korrekturen; diese sind absichtlich als Evidenz erhalten geblieben.

## Vorgeschlagener Issue-Titel

`Android/Web: Ungelesene Benachrichtigungen an Inbox/Glocke sichtbar signalisieren`

## Originale Notiz

> - Wenn neue benachrichtigungen
>      keine info an inbox

## Problem

Neue ungelesene Benachrichtigungen sind am Einstiegspunkt „Inbox“ auf Android
aktuell nicht signalisiert. Android besitzt zwar lokal einen reaktiven Zähler für
ungelesene Benachrichtigungen, nutzt ihn aber nicht am unteren Navigationstab.

Die Weboberfläche zeigt bereits eine rote Zahl an der Glocke. Diese Zahl bildet
die gewünschte Nutzerinformation nicht in der neuen, einheitlichen Form ab: Der
Eintrag soll als diskreter Punkt signalisiert werden, nicht als numerischer Zähler.

## Ziel

Wenn mindestens eine Benachrichtigung im Benachrichtigungs-Posteingang ungelesen
ist, zeigt der Android-Inbox-Tab beziehungsweise die Web-Glocke einen kleinen,
statischen Punkt ohne Zahl. Sobald keine ungelesene Benachrichtigung mehr besteht,
verschwindet der Punkt.

Der Hinweis ist unabhängig davon, ob Push-Benachrichtigungen für eine Kategorie
aktiviert oder auf einem Gerät erfolgreich zugestellt wurden.

## Vorgeschlagenes Konzept

### Nutzererlebnis

- Der geschlossene Android-Inbox-Tab und die geschlossene Web-Glocke zeigen einen
  kleinen Punkt, sobald mindestens eine ungelesene Benachrichtigung vorhanden ist.
- Der Punkt enthält keine Zahl.
- Der Punkt bleibt bestehen, wenn die Inbox nur geöffnet wird.
- Der Punkt verschwindet erst, wenn die letzte ungelesene Benachrichtigung einzeln
  oder über „Alle als gelesen“ gelesen wurde.
- Innerhalb der geöffneten Inbox darf eine vorhandene Anzahl weiterhin angezeigt
  werden.
- Ein Screenreader erhält eine textuelle Information über ungelesene
  Benachrichtigungen.

### Aktualität

- Bei bestehender Verbindung wird der Punkt ohne manuelles Neuladen aktualisiert.
- Nach einem Offline-Zeitraum, einem App-Neustart oder einem Reconnect wird der
  aktuelle Server-/Inbox-Zustand bei der nächsten Synchronisierung übernommen.
- Ein kurzzeitiger Verbindungsfehler darf einen bereits bekannten ungelesenen
  Zustand nicht fälschlich als vollständig gelesen darstellen.

### Technische Leitlinie

- Android leitet den Punkt aus dem bestehenden lokalen Zustand ungelesener
  Benachrichtigungen ab.
- Web ersetzt die bestehende numerische Glockenmarkierung durch einen Punkt.
- Der Live-Update-Weg wird für bestehende Benachrichtigungserzeugungen konsistent
  ergänzt: Eine neue gespeicherte Benachrichtigung muss die Clients veranlassen,
  ihren Inbox-/Ungelesen-Zustand zu aktualisieren.
- Der Lesestatus bleibt serverseitig durch bestehende `read_at`-Semantik
  bestimmt und wird zwischen Android und Web synchronisiert.
- Es werden keine neuen Benachrichtigungskategorien, Empfängerregeln oder
  Auslöser erfunden.

## Scope

### In Scope

- Android: sichtbarer Punkt am unteren Inbox-Navigationseintrag.
- Web: Punkt ohne Zahl an der Benachrichtigungsglocke.
- Gleicher Zustand auf beiden Clients, basierend auf ungelesenen Inbox-Einträgen.
- Alle bestehenden Benachrichtigungskategorien:
  neue Termine, Terminänderungen, Kommentare/Reaktionen, Kalendereinladungen,
  Aufgaben, Erinnerungen, Mitgliedschaftsänderungen und nicht mehr verfügbare
  Ziele.
- Sofortige Aktualisierung bei bestehender Verbindung über den vorhandenen
  bzw. korrekt ergänzten Live-Update-/SSE-Weg.
- Synchronisierung beim Start und nach Reconnect.
- Aktualisierung nach „Als gelesen“ und „Alle als gelesen“.
- Screenreader-Information und ausreichender visueller Kontrast.
- Automatisierte Tests für Android, Web und den betroffenen Backend-Live-Update-Weg.

### Außerhalb des Scopes

- Änderung von Push-Berechtigungen oder Push-Kategoriepräferenzen.
- Änderung der Android-Systembenachrichtigung.
- Neue Benachrichtigungskategorien, Auslöser, Empfängerregeln oder Texte.
- Automatisches Gelesen-Markieren beim bloßen Öffnen der Inbox.
- Änderung der geöffneten Inbox-Inhalte, Sortierung, Filter, Navigation oder
  Zielauflösung.
- Austausch der bestehenden `Notification`-/`Notification Inbox`-Domänenbegriffe.

Diese Abgrenzung folgt der verbindlichen späten Korrektur aus
[Q36/A36](#q36a36--scope-aufteilen); frühere widersprüchliche Scope-Antworten
bleiben im Interview als Evidenz erhalten.

## Relevante Codebefunde

Stand: lokaler, sauberer Arbeitsbaum bei Commit
[`511ab0c`](https://github.com/Pr3st0n007/TimeLeaf/commit/511ab0c).

- Android kann ungelesene Benachrichtigungen bereits als `Flow<Int>` beobachten:
  [`NotificationDao.kt`](https://github.com/Pr3st0n007/TimeLeaf/blob/511ab0c/android/app/src/main/kotlin/com/timeleaf/data/db/dao/NotificationDao.kt#L12-L16)
  und
  [`NotificationRepository.kt`](https://github.com/Pr3st0n007/TimeLeaf/blob/511ab0c/android/app/src/main/kotlin/com/timeleaf/data/repository/NotificationRepository.kt#L53-L55).
- `BottomNavigationBar` rendert den Inbox-Tab derzeit nur mit Icon und Beschriftung,
  ohne Badge:
  [`MainActivity.kt`](https://github.com/Pr3st0n007/TimeLeaf/blob/511ab0c/android/app/src/main/kotlin/com/timeleaf/ui/MainActivity.kt#L520-L573).
- Android versteht Live-Update-Nachrichten des Typs `notification_created` und kann
  vollständige Benachrichtigungs-DTOs lokal einfügen oder andernfalls alle Daten neu
  laden:
  [`SseSyncClient.kt`](https://github.com/Pr3st0n007/TimeLeaf/blob/511ab0c/android/app/src/main/kotlin/com/timeleaf/data/sync/SseSyncClient.kt#L267-L350)
  und
  [`SyncRepository.kt`](https://github.com/Pr3st0n007/TimeLeaf/blob/511ab0c/android/app/src/main/kotlin/com/timeleaf/data/repository/SyncRepository.kt#L285-L295).
- Web fragt den ungelesenen Zähler alle 30 Sekunden ab und zeigt derzeit eine Zahl
  (`9+` ab zehn):
  [`NotificationBell.tsx`](https://github.com/Pr3st0n007/TimeLeaf/blob/511ab0c/apps/web/src/components/notifications/NotificationBell.tsx#L86-L90)
  und
  [`NotificationBell.tsx`](https://github.com/Pr3st0n007/TimeLeaf/blob/511ab0c/apps/web/src/components/notifications/NotificationBell.tsx#L264-L276).
- `SyncProvider` invalidiert Web-Benachrichtigungsabfragen bei
  `notification_created`:
  [`SyncProvider.tsx`](https://github.com/Pr3st0n007/TimeLeaf/blob/511ab0c/apps/web/src/components/app-shell/SyncProvider.tsx#L98-L104).
- Backend-SSE-Nachrichten sind für Kalendereinladungen und bestimmte
  Erinnerungsauslösungen vorhanden:
  [`calendars.routes.ts`](https://github.com/Pr3st0n007/TimeLeaf/blob/511ab0c/packages/backend/src/calendars/calendars.routes.ts#L123)
  und
  [`calendar-reminders.service.ts`](https://github.com/Pr3st0n007/TimeLeaf/blob/511ab0c/packages/backend/src/notifications/calendar-reminders.service.ts#L59).
- Der gemeinsame Pfad `createAndDispatch` speichert und versendet Benachrichtigungen,
  sendet aber derzeit nicht selbst `notification_created` über SSE:
  [`notifications.service.ts`](https://github.com/Pr3st0n007/TimeLeaf/blob/511ab0c/packages/backend/src/notifications/notifications.service.ts#L187-L215).

## Alternativen und Trade-offs

### 1. Numerischer Badge

**Nicht gewählt.** Die Zahl vermittelt mehr Information, ist aber in der
bestätigten Anforderung ausdrücklich nicht gewünscht. Webs bisheriges `9+` wird
daher entfernt.

### 2. Punkt verschwindet beim bloßen Öffnen

**Nicht gewählt.** Das Öffnen der Inbox ist keine Lesebestätigung und darf den
ungelesenen Serverzustand nicht verändern.

### 3. Punkt ist von Push-Zustellung abhängig

**Nicht gewählt.** Eine deaktivierte oder fehlgeschlagene Push-Zustellung darf
einen dauerhaft gespeicherten Inbox-Eintrag nicht unsichtbar signalisieren.
Dies entspricht dem bestehenden Glossar, in dem Push-Präferenz und Inbox-Verlauf
getrennt definiert sind.

## Glossar-Snapshot

Aus der lokalen, veröffentlichten Repository-Datei
[`GLOSSARY.md`](https://github.com/Pr3st0n007/TimeLeaf/blob/511ab0c/GLOSSARY.md):

> **Notification (Benachrichtigung)**: A user-specific message about an activity
> or an upcoming event, independent of how it is delivered.

> **Push Notification Preference (Push-Benachrichtigungspräferenz)**:
> A category-specific, user-specific decision about whether a notification may be
> delivered as a push notification. It does not remove the notification from the
> in-app notification history.

> **Notification Inbox (Benachrichtigungs-Posteingang)**:
> The in-app collection of a user's notifications, where each notification can be
> reviewed and marked read or unread.

Für dieses Issue ist kein ADR erforderlich: Es wählt keine schwer umkehrbare
Architekturentscheidung und führt keinen neuen Domänenbegriff ein.

## Annahmen

- „Neu“ bedeutet im Rahmen dieses Issues „ungelesen“ (`read_at` ist leer), nicht
  „erst seit dem letzten App-Start erzeugt“.
- „Inbox“ bedeutet den bestehenden Benachrichtigungs-Posteingang.
- Die lokale Android-Datenbank ist die geeignete UI-Quelle, solange sie mit dem
  Server synchronisiert wird.
- Unterbrochene Verbindungen erlauben nur Aktualität beim Start/Reconnect, nicht
  kontinuierliche Hintergrundgarantien.
- Das Issue ändert keine Push-Präferenz, auch wenn die frühere Interview-Auswahl
  dies zunächst widersprüchlich einschloss.

## Offene Fragen

Keine für den verbindlich bestätigten Scope. Die konkrete Farbe, Abmessung und
Position des Punktes wird innerhalb der bestehenden Material-/Web-Designsysteme
mit ausreichendem Kontrast umgesetzt und in Rendering-/Komponententests
abgesichert.

## Verifizierbare Akzeptanzkriterien

- [ ] Wenn für den angemeldeten Nutzer keine ungelesene Benachrichtigung besteht,
      zeigen Android-Inbox-Tab und Web-Glocke keinen Punkt.
- [ ] Wenn Nutzer A für Nutzer B eine bestehende Art von Benachrichtigung erzeugt,
      erscheint bei B ohne manuelles Neuladen ein Punkt an Inbox/Glocke, sofern eine
      bestehende Live-Verbindung vorhanden ist.
- [ ] Das gilt für jede bestehende Benachrichtigungskategorie, nicht nur für
      Kalendereinladungen oder Erinnerungen.
- [ ] Der Punkt erscheint unabhängig davon, ob die Push-Präferenz für diese
      Kategorie aktiviert oder Push erfolgreich zugestellt wurde.
- [ ] Am Einstiegspunkt wird keine Zahl angezeigt.
- [ ] Das Öffnen der Inbox entfernt den Punkt nicht.
- [ ] Einzelnes Lesen der letzten ungelesenen Benachrichtigung entfernt den Punkt.
- [ ] „Alle als gelesen“ entfernt den Punkt unmittelbar auf dem aktuellen Client.
- [ ] Nach Synchronisierung verschwindet der Punkt auf dem anderen Client, wenn
      Benachrichtigungen dort auf gelesen synchronisiert wurden.
- [ ] Nach Offline-/Reconnect oder App-/Seitenneustart bildet der Punkt den
      synchronisierten ungelesenen Serverstand ab.
- [ ] Screenreader erhalten eine verständliche Information über das Vorhandensein
      ungelesener Benachrichtigungen, ohne eine Zählung im Einstiegspunkt
      vorauszusetzen.
- [ ] Push-Einstellungen, Systembenachrichtigungen, Erzeugungsregeln und Inhalte
      der geöffneten Inbox bleiben funktional unverändert.

## Testplan

### Android

- Compose-/Robolectric-Test des unteren Navigationseintrags:
  - kein Badge bei null ungelesenen Einträgen,
  - ein Punkt bei mindestens einem ungelesenen Eintrag,
  - kein Zahlentext im Badge.
- Repository-/ViewModel-Test für reaktive Änderungen des lokalen ungelesenen
  Zustands.
- SSE-/Sync-Test für eine vollständige `notification_created`-Nachricht sowie für
  eine reine Invalidierungsnachricht.
- Test, dass Push-Präferenzen den Inbox-Punkt nicht filtern.
- Test, dass Lesen der letzten Nachricht den Punkt entfernt.

### Web

- Komponententest oder Playwright-Test für einen sichtbaren Punkt statt `1`, `9+`
  oder anderer Zählung.
- `notification_created` invalidiert den ungelesenen Zähler ohne manuelles Neuladen.
- Punkt bleibt nach Öffnen der Glocke bestehen.
- „Alle als gelesen“ entfernt den Punkt.
- Barrierefrei benannter Zustand ist vorhanden.

### Backend

- Testet, dass alle bestehenden `createAndDispatch`- und
  `createEventUnavailableAndDispatch`-Pfade denselben geeigneten Live-Update-Hinweis
  auslösen.
- Testet, dass die Nachricht nutzerspezifisch bleibt und nicht an andere Konten
  gesendet wird.
- Prüft, dass Push-Zustellungsfehler die gespeicherte Inbox-Benachrichtigung und
  deren Live-Update nicht unterdrücken.

## Reproduktion / Erwartung

Die Notiz ist eine Funktionsbeobachtung und enthält keinen detaillierten
Reproduktionsbericht. Der geplante Reproduktionsfall ist:

1. Nutzer B hat null ungelesene Benachrichtigungen.
2. Nutzer A erzeugt für B eine Benachrichtigung, zum Beispiel einen neuen Termin
   in einem gemeinsamen Kalender.
3. B hat die Android-App oder Web-App geöffnet.

**Ist:** Auf Android existiert am Inbox-Tab kein Hinweis. Web zeigt eine Zahl;
einige Benachrichtigungswege können außerdem erst beim 30-Sekunden-Polling oder
einem manuellen Neuladen aktualisiert werden.

**Soll:** B sieht ohne manuelles Neuladen einen kleinen Punkt am Inbox-/Glocken-
Einstieg. Der Punkt bleibt bis zur Lesemarkierung.

## Interview-Transkript

<details>
<summary>Vollständige verfügbare Interviewspur, in Reihenfolge</summary>

### Original

**Nutzer:**
> - Wenn neue benachrichtigungen
>      keine info an inbox

### Runde 1

**Agent Q1 – Geltungsbereich:** Ist das Verhalten eine Android-Anforderung für
den unteren Tab „Inbox“ oder soll dieselbe Anforderung auch die Web-Oberfläche
(Benachrichtigungsglocke) betreffen?
**Nutzer:** `Android und Web`

**Agent Q2 – gewünschte Anzeige:** Was soll bei neuen ungelesenen
Benachrichtigungen am Inbox-Tab sichtbar sein?
**Nutzer:** `Kleiner Punkt/Badge ohne Zahl`

**Agent Q3 – Aktualisierung:** Wann soll der Hinweis erscheinen beziehungsweise
verschwinden?
**Nutzer:** `Sofort bei neuer Benachrichtigung; verschwindet, sobald alles gelesen ist`

**Nutzer, Ergänzung:** leer.

### Runde 2

**Agent Q4 – Push unabhängig vom Inbox-Hinweis:** Soll der Inbox-Punkt auch
erscheinen, wenn Push-Benachrichtigungen für die betreffende Kategorie
deaktiviert sind?
**Nutzer:** `nein`

**Agent Empfehlung zu Q4:** Ja. Push und dauerhaft gespeicherter Inbox-Eintrag
sind getrennte Konzepte; der Punkt informiert über ungelesene Inbox-Inhalte, nicht
über Gerätezustellung.
**Nutzer, Zusatz:** leer.

**Agent Q5 – Bedeutung des Öffnens:** Was soll passieren, wenn der Nutzer die
Inbox nur öffnet?
**Nutzer:** `Punkt bleibt bestehen, bis Einträge einzeln oder alle als gelesen markiert sind`

**Agent Q6 – Hintergrund und Reconnect:** Welche Aktualitätsgarantie brauchst du,
wenn die App oder der Browser während einer neuen Benachrichtigung nicht aktiv
verbunden ist?
**Nutzer:** `Beim nächsten Start/Wiederöffnen möglichst sofort synchronisieren; Hinweis erscheint dann`

**Agent Q7 – Barrierefreiheit:** Soll der Punkt zusätzlich eine nicht sichtbare
Screenreader-Information wie „ungelesene Benachrichtigungen“ bieten, ohne die
Anzahl offenzulegen?
**Nutzer:** `true`

**Agent Q8 – Darstellung des Punktes:** Welcher visuelle Zustand passt am besten?
**Nutzer:** `Kleiner farbiger Punkt am Inbox-/Glocken-Icon, bei ungelesen sichtbar`

**Nutzer, weitere Randfälle:** leer.

### Runde 3

**Agent:** Q4/A4 widerspricht dem bestehenden Domänenmodell. In welcher Bedeutung
gilt die Antwort?

**Agent Q9 – Verhältnis zwischen Push und Inbox-Punkt:**
**Nutzer:** `A: Punkt erscheint für jede ungelesene Inbox-Benachrichtigung, unabhängig von Push-Einstellung/Zustellung`

**Agent Q10 – Korrektur von Q4/A4:**
**Nutzer:**
> Korrektur zu Q4/A4: Der Inbox-Punkt zeigt ungelesene Benachrichtigungen unabhängig davon, ob Push aktiviert oder zugestellt wurde.

**Agent Q11 – Kategorien / Ausnahmen:**
**Nutzer:** `Alle ungelesenen Benachrichtigungsklassen`

**Agent Q12 – Gleicher Zustand auf Android und Web:**
**Nutzer:** `ja`

**Nutzer, wichtiger Zweck:**
> info,. dass was neues da ist

### Runde 4

**Agent Q13 – Zahl außerhalb versus innerhalb der Inbox:** Soll „ohne Zahl“ nur
für den Punkt am Navigationseintrag gelten, oder auch für vorhandene Stellen
innerhalb der geöffneten Inbox?
**Nutzer:** `Nur am Navigationseintrag/Glocken-Icon: innen darf weiterhin die Anzahl angezeigt werden`

**Agent Q16 – Explizite Ausschlüsse:**
**Nutzer:** `Keine expliziten Ausschlüsse`

**Agent Q17 – Konkretes Akzeptanzszenario:**
**Nutzer:**
> Nutzer A erzeugt für Nutzer B eine Benachrichtigung. Bei B erscheint ohne manuelles Neuladen ein Punkt an Inbox/Glocke. Nach „Alle als gelesen“ verschwindet der Punkt auf dem aktuellen Gerät und nach Synchronisierung auch auf dem anderen Client.

**Nutzer, Korrekturen:** leer.

### Runde 5

**Agent Q19 – Gemeinsames Verständnis bestätigen:**
**Nutzer:** `ja`

**Agent Q20 – Scope dennoch auf den Signalpunkt begrenzen:**
**Nutzer:** `voller scope`

**Agent Q21 – Bestätigung / Korrekturen im Wortlaut:**
**Nutzer:** `passt so`

### Runde 5a – Scope widersprüchlich

**Agent Q22 – Komponenten im „vollen Scope“:**
**Nutzer:**
> Android: Punkt am unteren Inbox-Tab, Web: Punkt statt Zahl an der Benachrichtigungsglocke, Sofortige Client-Aktualisierung bei bestehender Verbindung (SSE/entsprechender Live-Update-Weg), Synchronisierung beim Start und nach Reconnect, Serverseitige Auslösung/Verknüpfung bestehender Benachrichtigungsarten, Push-Zustellung und Push-Einstellungen, Erzeugung neuer Benachrichtigungskategorien oder -regeln, Inhalt, Gestaltung und Verhalten der geöffneten Inbox, Screenreader und visuelle Kontraste, Tests für Android, Web und Backend

**Agent Q23 – Push-Einstellungen als Teil des Issues:**
**Nutzer:** `true`

**Agent Q24 – Neue Kategorien als Teil des Issues:**
**Nutzer:** `true`

**Agent Q25 – Geöffnete Inbox neu gestalten:**
**Nutzer:** `true`

**Agent Q26 – Bedeutung von „voller Scope“ im Wortlaut:**
**Nutzer:**
> Gemeint ist der vollständige technische Scope für den Punkt auf Android und Web inklusive Live-Aktualisierung, Synchronisierung, Barrierefreiheit und Tests, aber ohne Änderung von Push-Regeln, neuen Kategorien oder Inbox-Verhalten.

### Runde 5b – Widerspruch nicht gelöst

**Agent Q27 – Gültige Scope-Korrektur:**
**Nutzer:** `B: „Voller Scope“ umfasst auch Push-Einstellungen, neue Benachrichtigungskategorien/-regeln und Änderungen am geöffneten Inbox-Verhalten`

**Agent Q28 – Verbindliche Korrektur im Wortlaut:**
**Nutzer:**
> Korrektur zu Q22–Q25: Gemeint ist nur der vollständige technische Scope für den ungelesen-Punkt auf Android und Web inklusive Live-Aktualisierung, Synchronisierung bestehender Benachrichtigungen, Barrierefreiheit und Tests. Push-Regeln, neue Kategorien und das Verhalten/Inhalte der geöffneten Inbox werden nicht geändert.

**Agent Q29 – nur bei Misch-Scope:**
**Nutzer:** leer.

### Runde 5c – Scope bindend gewählt

**Agent Q31 – Welche Aussage ist verbindlich?**
**Nutzer:**
> Signalpunkt plus Änderungen an Push-Einstellungen, neue Kategorien und geöffnetem Inbox-Verhalten

### Runde 6

**Agent Q32 – Gewünschte Änderung an Push-Einstellungen:**
**Nutzer:** `Push-Präferenz soll pro Kategorie weiterhin den Zustand bestimmen; Inbox bleibt unabhängig`

**Agent Q33 – Neue Benachrichtigungskategorien:**
**Nutzer:** `alle`

**Agent Q34 – Änderung im geöffneten Inbox-Verhalten:**
**Nutzer:** `Noch unklar / brauche Vorschläge`

**Agent Q35 – Verbindliches Erfolgskriterium für den erweiterten Scope:**
**Nutzer:** `Noch zu definieren, abhängig von den Antworten zu Q32–Q34.`

### Runde 7 / endgültige Workflow-Korrektur

**Agent:** Zusätzliche Push-, Kategorie- und Inbox-Änderungen sind ohne eigene
Spezifikationen nicht verifizierbar und würden den Workflow für „eine Notiz/ein
Issue“ verletzen.

<a id="q36a36--scope-aufteilen"></a>

**Agent Q36 – Scope aufteilen:**
**Nutzer:**
> ich folge komplett deinen empfehlungen.

Die verfolgte Empfehlung lautete:

> Dieses Issue nur für ungelesen-Punkt end-to-end; Push/Kategorien/Inhaltsänderungen in spätere eigene Notizen/Issues

**Agent Q37 – Zusätzliche Bestätigung:**
**Nutzer:** leer.

Diese letzte Antwort wird als verbindliche Scope-Korrektur verstanden.

</details>

## Veröffentlichungshinweis

Das Ziel-Repository ist **private**. Vor Veröffentlichung sind der vollständige
Issue-Body, dieser Veröffentlichungshinweis und die Beibehaltung der widersprüchlichen
Zwischenantworten ausdrücklich durch den Nutzer zu prüfen. Es gibt keine externen
oder sensiblen Anhänge.
