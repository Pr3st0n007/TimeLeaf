# Entwurf zur Prüfung: Nicht mehr verfügbare Kalendereinladung in Android

**Status:** auf GitHub veröffentlicht als [Issue #168](https://github.com/Pr3st0n007/TimeLeaf/issues/168). Die Review-Metadaten am Anfang dieses Dokuments gehören nicht zum Issue-Body.

## Review-Metadaten (nicht Teil des Issue-Bodys)

- **Zielrepository:** `Pr3st0n007/TimeLeaf` (`https://github.com/Pr3st0n007/TimeLeaf`), als **privat** verifiziert.
- **Vorgeschlagener Issue-Titel:** `Android: Nicht mehr verfügbare Kalendereinladung im Benachrichtigungs-Posteingang korrekt darstellen`
- **Technischer Stand:** Befunde beziehen sich auf Commit `412547ab64129694b3af73b8dea8cd9dc9ef907e` auf `create-first-release`; vor einer Umsetzung gegen den dann aktuellen Stand prüfen.
- **Lokaler Arbeitsstand:** `GLOSSARY.md` wurde in diesem Interview um den Begriff „Nicht mehr verfügbare Kalendereinladung“ ergänzt. Die Glossaränderung ist lokal und nicht veröffentlicht. Sonstige Workspace-Änderungen wurden nicht vorgenommen.
- **Originalmaterial:** Zwei Android-Screenshots wurden bereitgestellt. Sie zeigen den Benachrichtigungs-Posteingang und anschließend die Kalenderansicht mit dem Hinweis, dass das Benachrichtigungsziel nicht verfügbar oder nicht mehr ausstehend ist. In den Bildern sind Personen- oder Kalendernamen sichtbar. Vor einer Veröffentlichung sollen die Screenshots redigiert oder weggelassen werden; sie sind nicht als Anlage in diesen Entwurf eingebettet.
- **Geplante Issue-Kommentare:** keine; das verfügbare Interview passt in den Issue-Body. Eine separate Veröffentlichung der Originalscreenshots wird nicht als erforderlich vorgeschlagen.
- **Offene Sensitivität:** Die Originalnotiz und das Interview enthalten keine Zugangsdaten. Die Screenshots können private Kalendernamen und Personenbezeichnungen enthalten.

---

# Issue-Body

## Originalnotiz

> Abgelaufene kalendereinladung öffnet trotzdem klaendermenü mit nachricht, dass nicht mehr verfügbar.die ansicht kann nur über den android zurü+ck button oder button oben links gelöst werden (dann kommt man zurück in die benachrichtigungen

Zwei Android-Screenshots wurden ergänzt. Das erste zeigt die Kalenderansicht mit der Meldung:

> Dieses Benachrichtigungsziel ist nicht verfügbar oder nicht mehr ausstehend. Die Nachricht bleibt ungelesen.

Das zweite zeigt den Benachrichtigungs-Posteingang mit der Eintragsart „Kalendereinladung“.

## Problem und Ziel

Eine alte Einladungsbenachrichtigung bleibt im Android-Benachrichtigungs-Posteingang tippbar, obwohl die zugehörige Kalendereinladung nicht mehr ausstehend ist. Beim Öffnen navigiert die App zunächst in die Kalenderansicht. Erst dort stellt sie fest, dass die Einladung nicht in der Liste der ausstehenden Einladungen vorhanden ist. Die Ansicht „Kalender“ zeigt anschließend einen allgemeinen Hinweis; nur der Android-Zurück-Button oder der Pfeil oben links führt zurück zum Posteingang.

Ziel ist, dass das Benachrichtigungsziel nicht erst nach einem Navigationswechsel aufgelöst wird. Der Nutzer bleibt bei der Benachrichtigung und sieht möglichst den konkreten Abschlusszustand: selbst angenommen, selbst abgelehnt, vom Einladenden zurückgezogen oder Kalender gelöscht. Ist ein Grund nicht belastbar feststellbar, bleibt ein neutraler Hinweis, dass die Einladung nicht mehr ausstehend ist.

Der bestehende Begriff „abgelaufen“ wird nicht als zeitbasierte Einladungsregel verstanden. Das Datenmodell kennt derzeit kein Ablaufdatum für Kalendereinladungen. Der kanonische Begriff lautet daher **nicht mehr verfügbare Kalendereinladung**.

## Reproduktion und Ist/Soll

1. Eine Kalendereinladung erzeugt im Android-Posteingang eine Benachrichtigung.
2. Die Einladung wird angenommen, abgelehnt, zurückgezogen oder ist wegen eines gelöschten Kalenders nicht mehr erreichbar.
3. Die alte Benachrichtigung „Kalendereinladung“ antippen.

**Ist:** Die Kalenderansicht wird geöffnet. Sie zeigt die Kalenderliste und den Hinweis „Dieses Benachrichtigungsziel ist nicht verfügbar oder nicht mehr ausstehend. Die Nachricht bleibt ungelesen.“ Der Nutzer muss über Zurück in den Posteingang wechseln.

**Soll:** Die App bleibt im Benachrichtigungs-Posteingang und zeigt direkt an der betroffenen Karte einen konkreten, belegbaren Ergebniszustand. Fehlt belastbare Statusinformation, erscheint nur ein neutraler Hinweis, dass die Einladung nicht mehr ausstehend ist. Eine abgeschlossene Einladung öffnet keine Kalenderansicht und bietet keine erneute Annahme/Ablehnung.

Diese Reproduktion und das Sollverhalten wurden im Interview bestätigt. [Q11/A11, Q13/A13, Q16/A16]

## Bestätigtes Konzept und Umfang

- Das Verhalten gilt für Benachrichtigungen aus dem In-App-Posteingang und für Android-Systembenachrichtigungen. [Q4/A4]
- Beim Tippen bleibt der Nutzer im Posteingang. Eine nicht mehr verfügbare Einladung navigiert nicht zur Kalenderansicht. [Q2/A2]
- Der Hinweis gehört direkt zur betroffenen Benachrichtigung, nicht als allgemeiner Fehler in eine andere Ansicht. [Q8/A8]
- Die Karte kann einen Ergebniszustand anzeigen, aber sie darf keine nicht mehr gültige Annahme-/Ablehnungsaktion ausführen. „Als gelesen markieren“ bleibt möglich. [Q3/A3, Q13/A13]
- Die Nachricht wird durch das Öffnen nicht automatisch als gelesen markiert. [Q3/A3]
- Nach eigener Annahme oder Ablehnung zeigt dieselbe Nachricht anschließend ihr Ergebnis. [Q9/A9]
- Mehrere Benachrichtigungen derselben Einladung zeigen nach Synchronisierung denselben aufgelösten Zustand. [Q14/A14]
- Bekannte Gründe werden getrennt dargestellt: vom aktuellen Nutzer angenommen, vom aktuellen Nutzer abgelehnt, vom Einladenden zurückgezogen, Kalender gelöscht und unbekannt/nicht belegbar. [Q6/A6, Q7/A7, Q12/A12]
- Offline darf der neutrale Fallback erscheinen; nach erfolgreicher Synchronisierung wird er durch einen belegbaren konkreten Status ersetzt. [Q16/A16]
- Das Issue ändert Android-Navigation und -Darstellung sowie nur so viel Statusinformation, wie für die belegbare Auflösung erforderlich ist. Es führt keine zeitbasierte Ablaufregel für Einladungen ein und gestaltet das Einladungsmodell nicht grundsätzlich neu. [Q1/A1, Q15/A15]
- Web bleibt außerhalb dieses Issue-Umfangs.

## Lokale Codebefunde

Die folgenden Links sind auf den oben genannten Commit gepinnt. Sie beschreiben den geprüften Stand, nicht eine zukünftige Implementierung.

- [`NotificationTarget.kt`](https://github.com/Pr3st0n007/TimeLeaf/blob/412547ab64129694b3af73b8dea8cd9dc9ef907e/android/app/src/main/kotlin/com/timeleaf/ui/notifications/NotificationTarget.kt) baut Kalendereinladungsbenachrichtigungen als Route `settings/calendars?...` auf. Es wird zunächst lediglich geprüft, ob Besitzer, IDs und Einladungstyp syntaktisch gültig sind.
- [`NotificationsScreen.kt`](https://github.com/Pr3st0n007/TimeLeaf/blob/412547ab64129694b3af73b8dea8cd9dc9ef907e/android/app/src/main/kotlin/com/timeleaf/ui/notifications/NotificationsScreen.kt) navigiert bei einer gültigen Route sofort. Nur bereits auf Serverdaten als `targetUnavailable` markierte Benachrichtigungen werden am Öffnen gehindert.
- [`CalendarsScreen.kt`](https://github.com/Pr3st0n007/TimeLeaf/blob/412547ab64129694b3af73b8dea8cd9dc9ef907e/android/app/src/main/kotlin/com/timeleaf/ui/settings/CalendarsScreen.kt) lädt die aktuellen ausstehenden Einladungen und setzt erst nach der Navigation `notificationError`, wenn die übergebene Einladung dort nicht mehr vorkommt. Der Hinweis erscheint dadurch in der Kalenderansicht.
- [`MainActivity.kt`](https://github.com/Pr3st0n007/TimeLeaf/blob/412547ab64129694b3af73b8dea8cd9dc9ef907e/android/app/src/main/kotlin/com/timeleaf/ui/MainActivity.kt) verwendet dieselbe Route für Intent-/Systembenachrichtigungen. Das aktuelle Verarbeitungsziel ist daher ebenfalls die Kalenderansicht, nicht der Posteingang.
- [`InvitesScreen.kt`](https://github.com/Pr3st0n007/TimeLeaf/blob/412547ab64129694b3af73b8dea8cd9dc9ef907e/android/app/src/main/kotlin/com/timeleaf/ui/settings/InvitesScreen.kt) bietet Annahme und Ablehnung nur in der nachgeladenen Pending-Invite-Liste an. Nach erfolgreicher Annahme kann ein spezieller Callback direkt in den Posteingang zurückspringen; die Nachricht selbst erhält dabei jedoch keinen Ergebniszustand.
- [`NotificationRepository.kt`](https://github.com/Pr3st0n007/TimeLeaf/blob/412547ab64129694b3af73b8dea8cd9dc9ef907e/android/app/src/main/kotlin/com/timeleaf/data/repository/NotificationRepository.kt) übernimmt bisher nur `target_unavailable`, Mitglied-ID und allgemeine Benachrichtigungsdaten. Ein Grund wie angenommen, abgelehnt oder zurückgezogen wird nicht modelliert.
- [`notifications.service.ts`](https://github.com/Pr3st0n007/TimeLeaf/blob/412547ab64129694b3af73b8dea8cd9dc9ef907e/packages/backend/src/notifications/notifications.service.ts) projiziert Kalendereinladungsbenachrichtigungen aktuell mit `member_id`, ohne zu prüfen, ob die Einladung noch ausstehend ist oder welchen Abschlusszustand sie hat.
- [`calendars.service.ts`](https://github.com/Pr3st0n007/TimeLeaf/blob/412547ab64129694b3af73b8dea8cd9dc9ef907e/packages/backend/src/calendars/calendars.service.ts) und [`calendars.repo.ts`](https://github.com/Pr3st0n007/TimeLeaf/blob/412547ab64129694b3af73b8dea8cd9dc9ef907e/packages/backend/src/calendars/calendars.repo.ts) speichern Annahme über `accepted_at`. Eine Ablehnung setzt `accepted_at` derzeit auf `null`, während ein Rückzug beziehungsweise eine Mitgliedsentfernung die Mitgliedszeile löscht und zusätzlich eine Zugriffsperre protokollieren kann. Aus dem aktuellen Vertrag lassen sich deshalb nicht alle gewünschten Gründe zuverlässig unterscheiden.
- [`InboxInviteNavigationTest.kt`](https://github.com/Pr3st0n007/TimeLeaf/blob/412547ab64129694b3af73b8dea8cd9dc9ef907e/android/app/src/test/kotlin/com/timeleaf/ui/settings/InboxInviteNavigationTest.kt) testet den erfolgreichen Rücksprung nach Annahme aus dem Posteingang. Es fehlt eine Prüfung dafür, dass eine nicht mehr verfügbare Einladung die Kalenderroute gar nicht erst öffnet und einen zustandsspezifischen Hinweis im Posteingang erhält.

## Begriffe — Glossar-Snapshot

Quelle: lokaler, nicht veröffentlichter Stand von `GLOSSARY.md`. Da die Änderung noch nicht committet wurde, gibt es bewusst keinen Repository-Link, der diesen Stand falsch darstellen würde.

> **Unavailable Calendar Invitation (Nicht mehr verfügbare Kalendereinladung)**:
> A calendar invitation that is no longer pending because it has been accepted,
> declined, withdrawn, or is otherwise no longer reachable.
> _Avoid_: expired calendar invitation (abgelaufene Kalendereinladung), unless a
> time-based expiry is explicitly defined.

Die bereits vorhandenen Glossarbegriffe bleiben fachlich maßgeblich:

> **Notification (Benachrichtigung)**: A user-specific message about an activity or an upcoming event, independent of how it is delivered.
>
> **Notification Inbox (Benachrichtigungs-Posteingang)**: The in-app collection of a user's notifications, where each notification can be reviewed and marked read or unread.

Ein ADR ist für das Interviewziel noch nicht anzubieten: Erst die unabhängige Entwicklerprüfung muss feststellen, ob die zusätzliche Statusinformation nur ein kleiner Vertragszusatz ist oder eine schwer reversierbare Änderung am Einladungsmodell erfordert.

## Alternativen und Abwägungen

### A. Nur die allgemeine Meldung in der Kalenderansicht belassen

Die kleinste Korrektur wäre, den vorhandenen Hinweis zu belassen oder sprachlich zu verbessern.

**Warum nicht gewählt:** Der bestätigte Kernfehler ist die unnötige Navigation in die Kalenderansicht. Außerdem verschleiert „nicht verfügbar“ bekannte Ergebnisse wie „angenommen“ oder „abgelehnt“.

### B. Nicht verfügbare Benachrichtigungen vollständig verstecken oder entfernen

Alte Einträge könnten beim nächsten Sync entfernt oder nicht angezeigt werden.

**Warum nicht gewählt:** Der Nutzer soll den Abschluss nachvollziehen können; die Nachricht bleibt ungelesen und ausdrücklich markierbar. Entfernen würde Verlauf und Ergebnis löschen.

### C. Immer zu einer allgemeinen Liste der Einladungen navigieren

Eine veraltete Einladungs-ID könnte stattdessen nur die aktuelle Einladungsliste öffnen.

**Warum nicht gewählt:** Sie würde weiterhin zu einer anderen Ansicht navigieren und nicht die konkrete Betroffenheit oder den Abschlussstatus der ursprünglichen Nachricht erklären.

### Gewählter Ansatz

Der Status wird an die Benachrichtigung gebunden und im Posteingang dargestellt. Der Öffnungsweg bleibt dort; nur noch gültige Einladungen navigieren zu Annahme/Ablehnung. Der Server darf nur belegbare Gründe liefern. Bei unklaren oder alten Daten gibt es einen neutralen, ehrlichen Fallback.

## Annahmen und technische offene Fragen

- Es gibt aktuell keine zeitbasierte Ablaufzeit für Kalendereinladungen. „Nicht mehr verfügbar“ ist ein Zustand, kein Ablaufdatum.
- Die Bilder und das Interview bestätigen das Navigationsproblem, aber nicht, welcher Abschlussgrund beim beobachteten Einzelfall vorlag. „Nicht mehr ausstehend“ ist daher die bestätigte Reproduktion; der konkrete damalige Grund ist **unbekannt**.
- Die aktuelle Ablehnungsimplementierung setzt `accepted_at` auf `null`, sodass Ablehnung und weiterhin ausstehende Einladung im bestehenden Datenmodell nicht zuverlässig getrennt werden können. Die Entwicklerprüfung muss entscheiden, wie ein eindeutiger, rückwärtskompatibler Ablehnungsstatus abgebildet wird.
- Rückzug und Kalenderlöschung sind fachlich verschiedene Zustände. Die Prüfung muss festlegen, welche vorhandenen Tabellen beziehungsweise Löschmarkierungen als belastbare Quelle dienen und wie alte lokale Daten behandelt werden.
- Android-Systembenachrichtigungen können beim Starten einer noch nicht aufgebauten Navigation ankommen. Der Entwickler muss die sichere Route in den Posteingang und einen markierten Ziel-Eintrag beziehungsweise Inlinehinweis designen.
- Es wird keine automatische Änderung des Lesestatus angenommen.

## Verifizierbare Abnahmekriterien

- [ ] Beim Tippen auf eine gültige, noch ausstehende Kalendereinladung bleibt der bisherige Öffnungsfluss zu Annahme/Ablehnung funktionsfähig.
- [ ] Beim Tippen auf eine nicht mehr verfügbare Kalendereinladung bleibt die App im Benachrichtigungs-Posteingang; die Kalenderansicht wird nicht geöffnet und kein zusätzlicher Back-Schritt ist nötig.
- [ ] Das gilt sowohl beim Öffnen aus dem In-App-Posteingang als auch beim Öffnen einer Android-Systembenachrichtigung, inklusive eines Starts der App aus geschlossenem Zustand.
- [ ] Die betroffene Benachrichtigung zeigt direkt an ihrer Karte einen Statushinweis statt eines globalen Fehlers in der Kalenderansicht.
- [ ] Für belegbare Zustände stehen unterscheidbare, lokalisierte Meldungen bereit: vom Nutzer angenommen, vom Nutzer abgelehnt, Einladung zurückgezogen, Kalender gelöscht.
- [ ] Kann der Zustand nicht belastbar bestimmt werden, wird neutral „nicht mehr ausstehend“ beziehungsweise eine gleichwertige ehrliche Formulierung gezeigt. Es werden keine unbewiesenen Gründe erfunden.
- [ ] Eine nicht mehr verfügbare Einladung zeigt keine aktiven Annahme-/Ablehnungsaktionen und navigiert nicht zum Einladungsziel.
- [ ] „Als gelesen markieren“ bleibt für eine solche Nachricht verfügbar. Das Öffnen und Anzeigen des Ergebnisses setzt die Nachricht nicht automatisch auf gelesen.
- [ ] Nach erfolgreicher Annahme oder Ablehnung zeigt dieselbe Einladungsbenachrichtigung den passenden Ergebniszustand, sobald der Nutzer wieder im Posteingang ist.
- [ ] Sind mehrere Benachrichtigungen derselben Einladung vorhanden, erhalten alle betroffenen lokalen Einträge nach Synchronisierung denselben Status.
- [ ] Offline zeigt der neutrale Fallback, soweit kein belegbarer lokaler Zustand vorliegt. Ein erfolgreicher Sync ersetzt ihn durch den spezifischen Zustand.
- [ ] Alte Benachrichtigungsdaten bleiben rückwärtskompatibel; fehlende neue Statusfelder verursachen keinen Absturz und keine falsche konkrete Aussage.
- [ ] Die Änderung führt kein zeitbasiertes Ablaufen von Einladungen ein.
- [ ] Deutsche, englische und spanische Ressourcen sind vorhanden und bleiben in allen unterstützten Sprachdateien schlüsselgleich.
- [ ] Android-Bottom-Navigation, Back-Stack und unsaved-changes-Logik bleiben für gültige Einladungen unverändert.
- [ ] Web wird durch dieses Issue nicht geändert.

## Prüfplan

1. Backend-/Service-Tests für die Statusprojektion einer Kalendereinladungsbenachrichtigung ergänzen: ausstehend, angenommen, eindeutig abgelehnt, zurückgezogen und Kalender gelöscht.
2. Rückwärtskompatibilität mit älteren Benachrichtigungs-Payloads prüfen: fehlender neuer Status führt zum neutralen Fallback.
3. Android-Unit-Tests für Routing ergänzen: gültige Einladung darf zur Annahme-/Ablehnungsroute navigieren; nicht verfügbare Einladung darf keine Kalenderroute erzeugen.
4. Compose-Renderingtests für den Posteingang ergänzen: Karte mit jedem Ergebnistyp, neutralem Fallback, ungelesen gelesen, sowie Verfügbarkeit ausschließlich von „Als gelesen markieren“.
5. Navigationstest erweitern: In-App-Tippen bleibt auf dem Posteingang; System-Intent aus laufender und kaltem App-Zustand führt ebenfalls in den Posteingang und markiert beziehungsweise zeigt den passenden Eintrag.
6. Die bestehende erfolgreiche Annahme aus `InboxInviteNavigationTest` erhalten und um das Ergebnis auf derselben Benachrichtigung erweitern. Fehlerhafte Annahme/Ablehnung muss weiterhin in der Einladung bleiben und darf keinen Abschlussstatus vortäuschen.
7. Offline-Sync-Fall prüfen: Fallback vor Verbindungsherstellung, konkreter Status nach erfolgreichem Refresh; unklare lokale Daten bleiben neutral.
8. Hell-/Dunkeldarstellung, 360-dp-Breite, größere Schrift, Screenreader-Semantik und Textüberlauf für längere lokalisierte Hinweise prüfen.
9. Betroffene Backend-Tests und Android-Unit-/Renderingtests ausführen. Keine Implementierung und keine Tests wurden in dieser Interviewphase durchgeführt.

## Vollständiges verfügbares Interviewprotokoll

Die Originalnotiz und die nachfolgenden sichtbaren Fragen und Antworten stammen aus dieser Unterhaltung. Leere Freitextfelder bleiben leer. Die Screenshots sind beschrieben, aber wegen möglicher Personen- und Kalenderbezeichnungen nicht eingebettet.

<details>
<summary>Interviewfragen und Antworten</summary>

### Runde 1

**Assistent:**

Ich kläre zuerst anhand des vorhandenen Android-Navigationspfads, was derzeit bei einer abgelaufenen Einladung passiert; danach frage ich nur die Entscheidungen, die aus Code und Screenshots nicht ableitbar sind.

Der Code bestätigt: Eine Einladungsbenachrichtigung navigiert zunächst zur Kalenderansicht; erst nach Laden der ausstehenden Einladungen wird dort erkannt, dass das Ziel nicht mehr existiert. „Abgelaufen“ ist im Datenmodell derzeit kein Ablaufdatum, sondern nur „nicht mehr ausstehend“. Ich kläre jetzt genau Bedeutung und gewünschtes Verhalten.

❓ **Q1 – Was bedeutet „abgelaufene Kalendereinladung“ hier?** Soll der Begriff „nicht mehr verfügbare Kalendereinladung“ für alle Einladungen gelten, die nicht mehr ausstehend sind – also etwa angenommen, abgelehnt, zurückgezogen oder wegen eines gelöschten Kalenders nicht mehr erreichbar?

➡️ **Empfehlung: ja.** Das Datenmodell kennt kein Ablaufdatum; „abgelaufen“ allein wäre daher irreführend.

❓ **Q2 – Was soll beim Tippen auf die alte Benachrichtigung passieren?** Soll die App im Benachrichtigungs-Posteingang bleiben und dort erklären, dass das Ziel nicht mehr verfügbar ist, statt vorher die Kalenderansicht zu öffnen?

➡️ **Empfehlung: ja.** Dadurch ist kein Zurücknavigieren nötig, und die Kalenderübersicht zeigt keinen irreführenden Fehlerzustand.

❓ **Q3 – Soll die Nachricht dabei ungelesen bleiben?** Soll sie weiterhin ungelesen bleiben und per „Als gelesen markieren“ bereinigt werden können, wie die derzeitige Meldung verspricht?

➡️ **Empfehlung: ja.** Eine nicht mehr nutzbare Nachricht bleibt sichtbar und nachvollziehbar, wird aber nicht automatisch als geöffnet gewertet.

❓ **Q4 – Soll dieses Verhalten für alle Öffnungswege gelten?** Soll dieselbe Regel sowohl beim Tippen im In-App-Posteingang als auch beim Öffnen einer Android-Systembenachrichtigung gelten?

➡️ **Empfehlung: ja.** Sonst bleibt dasselbe Problem über Push-Benachrichtigungen erreichbar.

❓ **Q5 – Reproduktion und genaue Ausgangslage**: Bitte beschreibe den zuletzt beobachteten Ablauf möglichst konkret: Wie wurde die Einladung ungültig (angenommen, abgelehnt, zurückgezogen oder Kalender gelöscht), wo war die alte Benachrichtigung danach sichtbar, und was war jeweils erwartet/ist tatsächlich passiert? Falls relevant, nenne auch Android-Version, Online-/Offline-Zustand und ob die App aktiv oder geschlossen war.

➡️ **Empfehlung:** Ein kurzer Ablauf mit Auslöser → Tippen → Ist-Verhalten → Soll-Verhalten genügt.

**Nutzer:**

- Q1: `Ja, „nicht mehr verfügbare Kalendereinladung“ umfasst jede Einladung, die nicht mehr ausstehend ist.`
- Q2: `Ja, im Benachrichtigungs-Posteingang bleiben und dort den Hinweis anzeigen. der hinweis ist generell nur bedingt richtig, da ja die einladung angenommen wurde. im prinzip wäre gut das ergebnis zu sehen. du hast angenommen, abgelehnt, user hat anfrage zurückgezogen...`
- Q3: `Ja, ungelesen lassen; manuell als gelesen markierbar.`
- Q4: `Ja, identisch für In-App- und Android-Systembenachrichtigungen.`
- Q5: *(leer)*

### Runde 2

**Assistent:**

Q1–Q4 sind geklärt. Besonders wichtig: Q2 zeigt, dass die heutige Standardmeldung sachlich zu grob ist; ich schärfe jetzt den Domänenbegriff und frage als Nächstes nach dem gewünschten Ergebnishinweis und der fehlenden Reproduktion.

**Bisher entschieden:** „Nicht mehr verfügbare Kalendereinladung“ ist der kanonische Begriff. Beim Tippen bleibt die App im Benachrichtigungs-Posteingang, die Nachricht bleibt ungelesen und manuell lesbar; das gilt für In-App- und Android-Systembenachrichtigungen.

❓ **Q6 – Welches Ergebnis soll bei einer nicht mehr verfügbaren Einladung sichtbar sein?** Soll die Benachrichtigung möglichst den konkreten Grund zeigen, z. B. „Du hast die Einladung angenommen“, „Du hast die Einladung abgelehnt“, „Der Einladende hat die Einladung zurückgezogen“ oder „Der Kalender wurde gelöscht“?

➡️ **Empfehlung: ja.** „Nicht verfügbar“ ist zu wenig, wenn die Einladung durch eine bekannte Entscheidung abgeschlossen wurde.

❓ **Q7 – Was passiert, wenn der konkrete Grund nicht mehr feststellbar ist?** Soll dann weiterhin ein ehrlicher allgemeiner Hinweis erscheinen, etwa „Diese Einladung ist nicht mehr ausstehend“, ohne einen Grund zu behaupten?

➡️ **Empfehlung: ja.** Alte, synchronisierte oder gelöschte Daten dürfen nicht als spezifischer Status ausgegeben werden, wenn dieser nicht belegbar ist.

❓ **Q8 – Wo soll der Hinweis erscheinen?** Soll der Ergebnishinweis direkt an der betroffenen Benachrichtigung erscheinen, statt als allgemeiner Hinweis am oberen Rand der später geöffneten Kalenderansicht?

➡️ **Empfehlung: ja.** So ist eindeutig, welche Nachricht betroffen ist; die Kalenderansicht bleibt frei von Benachrichtigungsfehlern.

❓ **Q9 – Soll sich eine bestehende Einladungsnachricht nach eigener Annahme/Ablehnung aktualisieren?** Wenn du in TimeLeaf eine Einladung aus dieser Benachrichtigung annimmst oder ablehnst und danach im Posteingang landest, soll dieselbe Nachricht das Ergebnis sichtbar machen, statt nur weiterhin „Kalendereinladung“ anzuzeigen?

➡️ **Empfehlung: ja.** Dann ist die Benachrichtigung selbst eine dauerhafte Rückmeldung auf die Handlung.

❓ **Q10 – Fehlende Reproduktion aus Q5**: Wie genau war die Einladung ungültig geworden, und was hast du danach getan (Auslöser → Tippen → Ist-Verhalten)? Bitte nenne auch, ob dies beim Tippen im Posteingang, über die Android-Benachrichtigung oder bei beiden Wegen auftrat.

➡️ **Empfehlung:** Ein konkretes Beispiel genügt. Zusätzliche Fälle kannst du anschließend nennen.

**Nutzer:**

- Q6: `Ja, den konkreten belegbaren Grund anzeigen.`
- Q7: `Ja, allgemein „nicht mehr ausstehend“ anzeigen, ohne Ursache zu erfinden.`
- Q8: `Ja, direkt an der betroffenen Benachrichtigung im Posteingang.`
- Q9: `Ja, dieselbe Nachricht zeigt Annahme oder Ablehnung als Ergebnis.`
- Q10: *(leer)*

### Runde 3

**Assistent:**

Die gewünschte Ergebnissemantik ist jetzt eindeutig. Da Q10 offen blieb, formuliere ich die konkrete Beobachtung aus Notiz und Screenshots als überprüfbare Reproduktion und kläre noch die letzten Randfälle für Scope und Akzeptanz.

❓ **Q11 – Reproduktion aus Screenshots bestätigen**: Trifft diese Beschreibung zu: Eine alte Benachrichtigung „Kalendereinladung“ wird im Posteingang angetippt, obwohl die Einladung nicht mehr ausstehend ist. Danach öffnet sich die Ansicht „Kalender“ mit drei Kalendern und dem Hinweis „Dieses Benachrichtigungsziel ist nicht verfügbar oder nicht mehr ausstehend“. Nur Zurück oder der Android-Back-Button führt zurück zum Posteingang.

➡️ **Empfehlung: ja.** Falls ein Teil abweicht, korrigiere nur diesen Teil.

❓ **Q12 – Welche Meldungen müssen bei bekannten Ergebnissen unterschieden werden?** Sollen mindestens diese Fälle eigene Texte erhalten: selbst angenommen, selbst abgelehnt, vom Einladenden zurückgezogen, Kalender gelöscht, und unbekannter Grund?

➡️ **Empfehlung: ja.** Der allgemeine Fallback ersetzt nur unbekannte Gründe, nicht bekannte Zustände.

❓ **Q13 – Interaktion mit einer nicht mehr verfügbaren Benachrichtigung**: Soll die betroffene Karte weiterhin angetippt werden können, um ihren Ergebniszustand anzuzeigen, aber nicht zur Kalenderansicht navigieren? Soll „Als gelesen markieren“ die einzige weitere Aktion bleiben?

➡️ **Empfehlung: ja.** Bestehendes Öffnen wird durch einen lokalen Hinweis ersetzt; Annahme/Ablehnung darf für eine abgeschlossene Einladung nicht erneut angeboten werden.

❓ **Q14 – Verhalten bei mehreren Nachrichten derselben Einladung**: Wenn dieselbe Einladung zu mehreren Benachrichtigungen geführt hat, soll jede betroffene Nachricht denselben aufgelösten Zustand anzeigen, sobald er durch Synchronisierung bekannt ist?

➡️ **Empfehlung: ja.** Alle lokalen Kopien müssen konsistent sein und dürfen nicht weiterhin so wirken, als sei die Einladung offen.

❓ **Q15 – Scope-Grenze**: Soll sich diese Änderung nur auf den Öffnungs-/Anzeigeweg der Android-Kalendereinladungsbenachrichtigung beziehen, ohne Ablaufregeln, Einladungszustände oder Serverdatenmodelle grundsätzlich neu zu entwerfen?

➡️ **Empfehlung: ja.** Nötige Statusmetadaten dürfen ergänzt werden, aber die Einladung selbst erhält keine neue zeitbasierte Ablaufregel.

❓ **Q16 – Offline-/Synchronisationsfall**: Wenn der Grund offline noch nicht bekannt ist, soll zunächst der allgemeine Fallback stehen und nach einer erfolgreichen Aktualisierung durch den konkreten Zustand ersetzt werden?

➡️ **Empfehlung: ja.** Die App bleibt auch offline verständlich und erfindet keinen Status.

**Nutzer:**

- Q11: `Ja, die beschriebene Reproduktion entspricht der Beobachtung.`
- Q12: `Ja, alle fünf genannten Fälle unterscheiden.`
- Q13: `Ja, Ergebnis lokal anzeigen; nicht navigieren; nur als gelesen markieren.`
- Q14: `Ja, alle betroffenen Nachrichten konsistent aktualisieren.`
- Q15: `Ja, Android-Öffnungs-/Anzeigeverhalten ändern, keine neue Ablaufregel.`
- Q16: `Ja, zunächst Fallback, nach Sync konkreten Status anzeigen.`

### Runde 4

**Assistent:**

**Problem**

Eine alte Android-Benachrichtigung „Kalendereinladung“ bleibt tappbar, obwohl die Einladung nicht mehr ausstehend ist. Beim Tippen öffnet die App die Kalenderansicht und zeigt dort „nicht verfügbar oder nicht mehr ausstehend“. Nur Zurück oder der Android-Back-Button führt zum Posteingang.

**Gewünschtes Verhalten**

- Beim Tippen bleibt die App im Benachrichtigungs-Posteingang; für System-Pushs wird ebenfalls dort der betroffene Zustand gezeigt.
- Die Karte zeigt einen konkreten, belegbaren Grund: selbst angenommen, selbst abgelehnt, vom Einladenden zurückgezogen oder Kalender gelöscht.
- Ist der Grund nicht feststellbar, heißt es neutral, dass die Einladung nicht mehr ausstehend ist.
- Nicht verfügbare Einladungen können nicht erneut angenommen/abgelehnt und nicht zur Kalenderansicht geöffnet werden.
- Die Nachricht bleibt ungelesen und kann mit „Als gelesen markieren“ bereinigt werden.
- Nach eigener Annahme/Ablehnung aktualisiert dieselbe Benachrichtigung ihren Ergebniszustand.
- Mehrere Benachrichtigungen derselben Einladung werden konsistent aktualisiert.
- Offline zeigt der neutrale Fallback; nach erfolgreicher Synchronisierung erscheint der konkrete Status.

**Domäne und Scope**

- Kanonischer Begriff: **nicht mehr verfügbare Kalendereinladung**; „abgelaufene Kalendereinladung“ vermeiden, da es keine zeitbasierte Ablaufregel gibt.
- Die Änderung betrifft Android-Öffnung und Darstellung von Kalendereinladungsbenachrichtigungen.
- Keine neue zeitbasierte Ablaufregel und kein generelles Redesign der Einladungszustände.

**Code-Befund**

- Aktuell wird vor dem Zielcheck zur Kalenderroute navigiert; die Prüfung geschieht erst nach dem Laden der ausstehenden Einladungen.
- Die heutige Meldung ist generisch und enthält keinen speicherbaren Grund; eine genaue technische Umsetzung bleibt für die unabhängige Entwicklerprüfung offen.

**Noch offene technische, später zu prüfende Punkte**

- Welche Backenddaten den jeweiligen Grund zuverlässig belegen.
- Ob die bestehende Statusinformation ausreicht oder additive Metadaten erforderlich sind.
- Wie die App System-Pushs mit einer noch nicht vorhandenen Posteingangs-Navigation behandelt.

❓ **Ist dieses gemeinsame Verständnis vollständig und korrekt, sodass wir als Nächstes den vollständigen GitHub-Issue-Entwurf ausarbeiten dürfen?**

➡️ **Empfehlung: ja.** Korrekturen bitte direkt unten angeben; nach deiner Bestätigung werden wir noch nichts veröffentlichen.

**Nutzer:**

- Bestätigung des gemeinsamen Verständnisses: `ja`
- Korrekturen oder fehlende Punkte: *(leer)*

</details>

## Veröffentlichungshinweis

Zielrepository ist **privat** (`Pr3st0n007/TimeLeaf`). Die Originalscreenshots werden vor einer Veröffentlichung nicht automatisch angehängt; eine Veröffentlichung mit Bildern erfordert eine separate Entscheidung über mögliche Personen- oder Kalendernamen. Die Freigabe dieses Entwurfs beziehungsweise seine Veröffentlichung würde weder Implementierung noch Schließung des Issues autorisieren.

Issue #168 wurde nach ausdrücklicher Freigabe des vollständigen Entwurfs und des privaten Zielrepositorys veröffentlicht. Es wurden keine Screenshots angehängt. Die Veröffentlichung autorisiert weder Implementierung noch Issue-Schließung.
