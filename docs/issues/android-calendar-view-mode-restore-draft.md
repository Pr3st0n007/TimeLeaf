# Android: Kalenderansicht (Woche/Tag) nach Rückkehr aus einem Termin beibehalten

## Originalnotiz

> Wenn ich in der wochenansicht einen termin öffne und zurück gehe, lande ich in der monatsansicht. Ich möchte aber wieder in der wocheansicht sein.

## Problem und Ziel

Wer in der Android-Wochenansicht einen Termin öffnet und anschließend zurückgeht (Zurück-Pfeil oder Android-Zurück-Geste), landet in der Monatsansicht statt in der Wochenansicht. Ziel: Nach der Rückkehr zeigt der Kalender wieder dieselbe Kalenderansicht und dasselbe Datum wie vor dem Öffnen des Termins.

Reproduktion:
1. Android-App, Kalender, Ansicht „Woche" wählen.
2. Einen Termin antippen (Termindetail öffnet).
3. Zurück-Pfeil oder Zurück-Geste.
4. Ist: Monatsansicht. Erwartet: dieselbe Wochenansicht. [Q2/A2]

Der Fehler ist laut Code auch für die Tagesansicht zu erwarten (siehe Codebefunde); das wurde im Interview als im Umfang bestätigt. Auf einem Gerät wurde nur der Wochenfall vom Nutzer berichtet.

## Bestätigtes Konzept und Umfang

- Nur Android. Das Web öffnet Termindetails als Modal und verlässt die Ansicht nicht. [Q1/A1]
- Die zuletzt gewählte Kalenderansicht (Monat, Woche, Tag) bleibt nach der Rückkehr aus dem Termindetail erhalten. [Q2/A2]
- Das angezeigte Datum (dieselbe Woche bzw. derselbe Tag) bleibt erhalten. Dieses Verhalten besteht bereits; es wird abgesichert, nicht neu gebaut. [Q3/A3]
- Die gewählte Kalenderansicht übersteht auch Drehen und Activity-Neustart durch das System. Ein vollständiger App-Neustart ist ausgeschlossen; dort bleibt der Start in der Monatsansicht. [Q4/A4]
- Das Widget-Verhalten (Rückkehr in die Monatsansicht über `monthView=true`) sowie Benachrichtigungen und Deep-Links, die eine Ansicht erzwingen, bleiben unverändert. Nur der normale Rückweg im Kalender wird geändert. [Q5/A5]

Nicht im Umfang: Web, persistente Speicherung über App-Neustarts, Änderungen an Widget, Benachrichtigungen, Deep-Links, Kalenderlogik oder Ansichtsdesign.

## Relevante Codebefunde

Pfade und Zeilen beziehen sich auf den lokalen Arbeitsstand; `CalendarScreen.kt` enthält dort unveröffentlichte Änderungen. Kein veröffentlichter Remote-Link wird behauptet, kein unabhängig geprüfter Stand des Default-Branches.

- `android/app/src/main/kotlin/com/timeleaf/ui/calendar/CalendarScreen.kt` (~Zeile 277–278): `selectedDate` ist mit `rememberSaveable` gespeichert, `viewMode` nur mit `remember` und Startwert `ViewMode.MONTH`. Beim Verlassen des Kalenders (Navigation zu `event_detail/...`, ~Zeilen 895–923) und bei Activity-Neuerstellung geht `viewMode` daher verloren, das Datum bleibt erhalten. Das erklärt die beobachtete Monatsansicht.
- Gleiche Navigation existiert in Wochen- und Tagesansicht (`onEventClick`), daher wird auch die Tagesansicht betroffen sein.
- `CalendarScreen.kt` (~Zeile 662–671) und `MainActivity.kt` (`navigateBackFromEventDetail`, Route `calendar?...&monthView={monthView}`): Das Widget erzwingt bewusst die Monatsansicht. `forceMonthView` setzt `viewMode = ViewMode.MONTH`.
- `enum class ViewMode { MONTH, WEEK, DAY }` in `CalendarScreen.kt`. Es existiert bereits ein Saver-Muster (`LocalDateStateSaver`) für `rememberSaveable`.
- `android/app/src/test/kotlin/com/timeleaf/ui/design/DesignRenderingTest.kt` enthält Ansichtsmenü-Tests (Menü-Auswahl), aber keinen Test zur Wiederherstellung des Ansichtsmodus.

## Technischer Ansatz und Abwägungen

Vorschlag: `viewMode` mit `rememberSaveable` und einem Saver speichern, analog zu `selectedDate`. Dadurch überlebt die Ansicht den Zurück-Weg aus dem Termindetail (Back-Stack-Zustand) und Activity-Neuerstellung, jedoch keinen vollständigen App-Neustart. Die `forceMonthView`-Logik bleibt unverändert und setzt die Monatsansicht weiterhin explizit.

Alternative: Ansicht in einem ViewModel oder in persistenten Einstellungen halten. Das würde auch App-Neustarts überdauern, widerspricht aber A4 und erhöht den Umfang. Nicht gewählt.

Zu prüfen in der Entwicklerprüfung: Ob ein erneutes Navigieren zum Kalender-Ziel (Tab-Wechsel, `launchSingleTop`) den gespeicherten Zustand bewusst oder unbeabsichtigt zurücksetzt, und wie sich der Effekt mit `forceMonthView` bei Deep-Links verträgt.

## Annahmen, offene Punkte und Risiken

- Annahme: Die Tagesansicht zeigt dasselbe Fehlverhalten wie die Wochenansicht. Das ist aus dem Code abgeleitet, noch nicht auf einem Gerät reproduziert.
- Annahme: Ein Tab-Wechsel weg vom Kalender und zurück ist nicht Teil der Anforderung; sein Verhalten soll nur nicht ungewollt verändert werden.
- Keine offenen fachlichen Fragen nach dem Interview. Keine Implementierungsfreigabe erteilt.

## Testplan

- Automatisierter Test: Der Ansichtsmodus wird gespeichert und wiederhergestellt (Wochen- und Tagesansicht), z. B. über Compose-Test mit `StateRestorationTester` oder Activity-Recreation.
- Automatisierter Test: Ein Deep-Link/Widget mit `monthView=true` landet weiterhin in der Monatsansicht.
- Manuell: Ablauf aus der Reproduktion für Woche und Tag. Zusätzlich Drehen des Geräts in der Wochenansicht.
- Android-CI: `./gradlew :app:assembleDebug :app:lintDebug :app:testDebugUnitTest`.

## Abnahmekriterien

- [ ] Wochenansicht öffnen, Termin antippen, Zurück-Pfeil oder Zurück-Geste: Es erscheint wieder dieselbe Wochenansicht mit derselben Woche. [Q2/A2, Q3/A3, Q6/A6]
- [ ] Dasselbe gilt für die Tagesansicht mit demselben Tag. [Q2/A2, Q6/A6]
- [ ] Die Monatsansicht verhält sich bei der Rückkehr unverändert. [Q2/A2]
- [ ] Drehen bzw. Activity-Neustart behält die gewählte Kalenderansicht. [Q4/A4]
- [ ] Nach vollständigem App-Neustart startet der Kalender wie bisher in der Monatsansicht. [Q4/A4]
- [ ] Rückkehr aus dem Widget sowie erzwungene Monatsansichten bei Benachrichtigungen und Deep-Links bleiben unverändert. [Q5/A5]
- [ ] Ein automatischer Test deckt Speichern und Wiederherstellen des Ansichtsmodus ab. [Q6/A6]
- [ ] Web ist unverändert. [Q1/A1]

## Glossar-Snapshot

Quelle: `GLOSSARY.md` im lokalen Workspace, Ergänzung neu und nicht committed. Kein veröffentlichter Repository-Link behauptet.

> **Calendar View Mode (Kalenderansicht)**:
> The time scale at which the calendar is displayed: month, week, or day. It is
> distinct from the displayed date, which determines which month, week, or day is shown.
> _Avoid_: Ansichtsmodus, view type

Kein ADR erforderlich: Die Änderung ist leicht umkehrbar und ohne schwerwiegende Abwägung.

## Interview-Transkript

<details>
<summary>Vollständiges verfügbares Transkript (Runde 1, Nutzer und KI)</summary>

Hinweis: Wiedergegeben sind alle sichtbaren Nachrichten. Zwischenmeldungen zu Werkzeugaufrufen und deren Rohausgaben sind nicht enthalten. Das Gerät und die Android-Version des Nutzers sind unbekannt.

**Nutzer (Originalnotiz, Aufruf von `/timeleaf-issue-workflow`):**

> Wenn ich in der wochenansicht einen termin öffne und zurück gehe, lande ich in der monatsansicht. Ich möchte aber wieder in der wocheansicht sein.

**KI (Befund und Runde 1):**

Ich habe den Code geprüft, noch nichts geändert.

**Befund**
- **Web:** Ein Termin öffnet dort ein Modal (CalendarClient.tsx, `detailEvent`). Die Ansicht wird nicht verlassen, das Web ist also vermutlich nicht betroffen.
- **Android:** In CalendarScreen.kt ist `viewMode` mit `remember` gespeichert, `selectedDate` dagegen mit `rememberSaveable`. Ein Termin in der Wochenansicht navigiert zu `event_detail/...`. Beim Zurückgehen wird der Kalender neu aufgebaut. `viewMode` springt auf den Startwert `MONTH` zurück, das Datum bleibt erhalten. Das passt zu deinem Bericht. Die Tagesansicht ist vermutlich genauso betroffen.
- **Weitere Rückkehrwege:** Das Widget landet bewusst in der Monatsansicht (`monthView=true`, MainActivity.kt `navigateBackFromEventDetail`). Dieser Weg ist ein eigener Fall.
- **Glossar und Doku:** `GLOSSARY.md` und `docs/` definieren „Wochenansicht" oder „Ansichtsmodus" bisher nicht. Ich ergänze den Begriff, sobald du ihn bestätigst.

**Runde 1**

❓ **Q1 – Plattform:** Meinst du die Android-App? Das Web wäre damit nicht betroffen.

➡️ Ja, nur Android.

---

❓ **Q2 – Ansichten:** Soll das Zurückgehen aus einem Termin in jeder Ansicht (Monat, Woche, Tag) wieder in der Ansicht landen, aus der du den Termin geöffnet hast? Zusätzlich zur Wochenansicht wäre also auch die Tagesansicht abgedeckt.

➡️ Ja, in allen drei Ansichten.

---

❓ **Q3 – Datum und Position:** Soll nach dem Zurückgehen auch dieselbe Woche (bzw. derselbe Tag) angezeigt werden wie vorher? Dieses Verhalten besteht bereits über `selectedDate`. Ich würde es nur absichern, nicht neu bauen.

➡️ Ja, nur absichern.

---

❓ **Q4 – Reichweite:** Gilt das nur für das Zurückgehen aus dem Termin (Zurück-Pfeil oder Android-Zurück-Geste)? Oder soll die zuletzt gewählte Ansicht auch Drehen und Systemneustart der Activity überstehen?

➡️ Es soll das Zurückgehen aus dem Termin und Drehen bzw. Activity-Neustart gelten. Ein kompletter App-Neustart ist ausgeschlossen. Dort bleibt der Start in der Monatsansicht.

---

❓ **Q5 – Widget und Deep-Links:** Soll das Widget-Verhalten (zurück in die Monatsansicht, `monthView=true`) unverändert bleiben? Gleiches gilt für Benachrichtigungen und Deep-Links, die eine Ansicht erzwingen.

➡️ Ja, unverändert. Nur der normale Rückweg aus dem Kalender wird geändert.

---

❓ **Q6 – Abnahme:** Reicht als Abnahmekriterium dieser Ablauf?
1. Wochenansicht öffnen.
2. Einen Termin antippen.
3. Zurück-Pfeil oder -Geste benutzen.
4. Es erscheint wieder dieselbe Wochenansicht.

Dasselbe gilt für die Tagesansicht. Dazu kommt ein automatischer Test für das Speichern bzw. Wiederherstellen des Ansichtsmodus.

➡️ Ja.

Bitte antworte pro Frage mit „ja" oder deiner Korrektur. Danach prüfe ich, ob weitere Fragen offen sind, und bereite den Issue-Entwurf vor. Veröffentlicht wird er erst nach deiner ausdrücklichen Freigabe.

**Nutzer:**

> ja zu allem

*Hinweis zur Zuordnung:* „ja zu allem" bestätigt die jeweils unter ➡️ genannte Empfehlung für Q1 bis Q6. In der Zusammenfassung oben beziehen sich A1–A6 auf diese bestätigten Empfehlungen.

</details>
