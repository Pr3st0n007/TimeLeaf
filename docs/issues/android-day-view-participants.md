# Android: Beteiligte statt Kalendername in den Tageslisten anzeigen

## Originalnotiz

> Ich möchte in der android app in der tagesübsersicht nicht den kalendernamen sehen sondern die beteiligten Personen (der status der personen interessiert mich auch nicht, nur, ob sie optional sind). Also selbes verhalten wie die tagesansicht bei dem monatswidget

Die ursprüngliche Nachricht enthielt einen Screenshot des Monatswidgets und der Android-Tagesansicht. Die Bilddatei liegt diesem Entwurf nicht bei und wird nicht automatisch veröffentlicht. Die textlichen Anforderungen sind im folgenden Interview bestätigt; eine spätere visuelle Prüfung des Originalbilds erfordert dessen erneute Bereitstellung.

## Problem und Ziel

Die Android-Tagesansicht zeigt unter dem Termintitel den Kalendernamen. Gewünscht sind stattdessen die sichtbaren beteiligten Personen, mit Kennzeichnung ausschließlich ihrer Optionalität. Die Tagesliste des Monatswidgets dient als Anregung, nicht als unverändert zu kopierende Status- oder Filterlogik.

Nachvollziehen: Einen Termin mit Beteiligten öffnen, zur Tagesansicht wechseln und die Unterzeile des Termins betrachten. Aktuell steht dort der Kalendername; erwartet werden Personennamen. Dieselbe Änderung gilt für die Tagesliste nach Antippen eines Tages in der Monatsansicht. Dies ist ein Änderungswunsch gegenüber der bestehenden Darstellung, kein nachgewiesener Laufzeitdefekt.

## Bestätigtes Konzept und Umfang

- Beide App-Tageslisten erhalten die neue Unterzeile. Widget, Termindetails und Aufgaben bleiben unverändert. Quelle: Q1, Antwort A1.
- Alle für die betrachtende Person sichtbaren Beteiligten erscheinen, auch bei nur einer Person. Ein aktiver Personenfilter schränkt die Terminmenge ein, nicht die Namen eines angezeigten Termins. Kalenderzugehörigkeit allein ist keine Teilnahme. Quelle: Q2, A1.
- Anzeige beispielsweise `Lennart · Anne (optional)`. Pflichtpersonen bekommen keinen Zusatz. Keine Offen-, Zusage- oder Absagekennzeichnung; auch Beteiligte mit Absage werden angezeigt, sofern ihre Namen sichtbar sind. Quelle: Q3, A1.
- Ohne vorhandene oder sichtbare Beteiligte entfällt die Unterzeile. Kein Ersatz durch den Kalendernamen. Lange Namenslisten werden vollständig mehrzeilig umgebrochen. Quelle: Q4, A1.

Nicht im Umfang: Widget-Anpassung, Änderungen der Teilnahmeantworten oder Optionalität, neue Berechtigungen, Änderungen der Terminfilterung, Aufgabenanzeige oder allgemeine Layoutkorrekturen.

## Relevante Codebefunde

Die Pfade beziehen sich auf den lokalen Arbeitsstand bei der Interviewvorbereitung, nicht auf einen unabhängig geprüften Remote-Stand:

- `android/app/src/main/kotlin/com/timeleaf/ui/calendar/CalendarScreen.kt`: `DayView` und `DayEventsSheet` übergeben den Kalendernamen an die gemeinsame `EventCard`; diese rendert ihn unter dem Titel.
- `android/app/src/main/kotlin/com/timeleaf/domain/model/Event.kt`: `Event` besitzt `participantIds`, aber keine vollständigen Teilnehmerdaten mit Anzeigenamen und Optionalität.
- `android/app/src/main/kotlin/com/timeleaf/data/network/ApiClient.kt`: `EventAttendeeDto` besitzt `display_name`, `response_status` und `is_optional`.
- `android/app/src/main/kotlin/com/timeleaf/ui/widgets/MonthWidgetData.kt`: Die Widget-Projektion beschränkt Namen auf ausgewählte Personen, entfernt abgesagte Beteiligte, ergänzt bei offenen Antworten ` (Offen)` und zeigt Namen nur bei mehr als einer ausgewählten Person. Diese Unterschiede werden für die App ausdrücklich nicht übernommen (Q2 und Q3).

## Technischer Ansatz und Abwägungen

Die gemeinsame Terminkarte soll statt des Kalendernamens eine Darstellung der berechtigt sichtbaren Beteiligten erhalten. Die konkrete Datenbereitstellung muss in der unabhängigen Entwicklerprüfung anhand der aktuellen Repository-, Cache- und Berechtigungspfade festgelegt werden; Personen-IDs allein reichen für die bestätigte Darstellung nicht aus. Bestehende autorisierte Datenpfade und Testhilfen bevorzugen. Keine Netzwerkanfragen aus einzelnen Kartenkompositionen und keine unbeschränkten wiederholten Abrufe pro Renderdurchlauf.

Die Widget-Formatierung unverändert zu übernehmen wäre einfacher, würde aber bestätigte Anforderungen verletzen: ausgeblendete Einzelpersonen, Statuszusätze und der Ausschluss abgesagter Beteiligter. Die vollständige mehrzeilige Anzeige erhöht die Kartenhöhe bei vielen Namen bewusst zugunsten der Vollständigkeit (Q4).

## Annahmen, offene technische Punkte und Risiken

- Keine offenen fachlichen Fragen nach A1. Keine Implementierungsfreigabe erteilt.
- Sichtbarkeit wird weiterhin vom bestehenden Berechtigungsmodell bestimmt. Keine Namen aus versteckten Teilnehmerlisten herleiten oder durch zusätzliche Rechte sichtbar machen.
- Vor Implementierung prüfen: Teilnehmerdatenpfad, Verhalten bei Ladefehlern, Offline-Verfügbarkeit, Aktualisierung nach Änderungen und Teilnehmerauflösung bei Serien beziehungsweise Einzelvorkommen. Diese technischen Eigenschaften wurden noch nicht vollständig untersucht und sind keine bestätigten neuen Offline- oder Sync-Anforderungen.
- Ein Abruffehler ist nicht mit einer erfolgreich geladenen leeren Liste gleichzusetzen. Bestehende Fehlerbehandlung bewahren; nötige fachliche Erweiterungen erneut abstimmen.
- Reihenfolge und Ersatzdarstellung für fehlende Anzeigenamen sind nicht eigens festgelegt; vorhandene autorisierte App-Konventionen prüfen und etwaige fachliche Lücken in der Entwicklerprüfung offenlegen.

## Glossar-Snapshot

Quelle: `GLOSSARY.md` im lokalen Workspace, neu und nicht committed. Kein veröffentlichter Repository-Link behauptet. Vollständiger relevanter Auszug:

> **Event Participant (Beteiligte Person)**:
> A person assigned to an event, independently of whether their response is pending, accepted, or declined. Calendar membership alone does not make someone an event participant.
>
> **Optional Participant (Optionale beteiligte Person)**:
> An event participant whose participation is not required. Optionality is separate from the participant's response status.
>
> **Response Status (Teilnahmestatus)**:
> A participant's pending response, acceptance, or decline of an event. This does not determine whether their participation is optional or required.

Kein ADR erforderlich: Die lokale Darstellungsänderung ist leicht umkehrbar und begründet keine schwer reversible Architekturentscheidung.

## Akzeptanzkriterien

- [ ] In `DayView` und `DayEventsSheet` stehen sichtbare Beteiligte statt des Kalendernamens; Widget, Termindetails und Aufgaben bleiben unverändert. (Q1, A1)
- [ ] Auch eine einzelne beteiligte Person erscheint. Bei aktivem Personenfilter bleiben alle berechtigt sichtbaren Namen des angezeigten Termins erhalten. (Q2, A1)
- [ ] Optionale Beteiligte tragen einen lokalisierten Zusatz, auf Deutsch `(optional)`; Pflichtpersonen keinen Zusatz. (Q3, A1)
- [ ] Offene, zugesagte und abgesagte Beteiligte erscheinen ohne Antwortstatus; die Optionalität ist unabhängig davon erkennbar. (Q3, A1)
- [ ] Ohne vorhandene beziehungsweise sichtbare Beteiligte entfällt die Unterzeile vollständig, ohne Kalendername als Ersatz und ohne Offenlegung verborgener Namen. (Q4, A1)
- [ ] Viele oder lange Namen werden vollständig umgebrochen, ohne Überlagerung mit Titel, Ort oder Bearbeiten-Schaltfläche. (Q4, A1)
- [ ] Bestehende Terminfarben, Zeitangaben, Navigation, Bearbeitungsrechte und Filterung funktionieren weiterhin.

## Verifikationsplan

- Bestehende Android-Testdateien erweitern statt eines neuen Testframeworks: fokussierte Tests für Namensdarstellung und Optionalität; null, eine und viele Personen; alle Antwortstatus; versteckte Teilnehmerlisten; aktiver Personenfilter.
- Beide Tageslisten prüfen. Bestehende Serien-/Berechtigungstests für den tatsächlich gewählten Datenpfad gezielt ergänzen oder ausführen.
- Rendering in heller/dunkler Darstellung bei 360dp und 480dp sowie Schriftgrößenfaktoren 1,0 und 1,3 prüfen; lange Namen, Ort und Bearbeitungsaktion einschließen. Screenshots tatsächlich sichten.
- Fokussierte Android-Tests und Kotlin-Kompilierung ausführen. Ungeprüfte Offline-, Geräte- oder Accessibility-Eigenschaften ausdrücklich ausweisen.

## Veröffentlichung und Datenschutz

Geplantes Ziel: `Pr3st0n007/TimeLeaf`, Sichtbarkeit am 09.11.2026 über GitHub geprüft: **privat**. Interview und Konzept enthalten die Beispielnamen Lennart und Anne. Keine Termintitel aus dem Screenshot übernommen. Keine Screenshots zum Upload vorgesehen, keine zusätzlichen Issue-Kommentare geplant. Es wurde nichts redigiert. Veröffentlichung erst nach ausdrücklicher Freigabe dieses Entwurfs und Zielrepositories. Veröffentlichung ist keine Implementierungsfreigabe.

## Interview

Das folgende Transkript enthält die vollständige verfügbare fachliche Interviewrunde wörtlich und in Reihenfolge. Die Originalnotiz steht oben wörtlich. Werkzeugausgaben, technische Fortschrittsmeldungen und Editor-/Terminalkontext sind kein Bestandteil des fachlichen Frage-Antwort-Transkripts; das Originalbild ist nicht eingebettet.

<details>
<summary>Vollständiges verfügbares Interview: Q1–Q4 und A1</summary>

### GitHub Copilot: Fragenrunde 1

Die App zeigt unter dem Termintitel aktuell den Kalendernamen. Das Widget zeigt dort Personennamen, allerdings mit „(Offen)“ und ohne abgesagte Beteiligte. Deine gewünschte Anzeige weicht davon also etwas ab.

**Q1 – Welche Ansichten?** Soll die Änderung sowohl für die Tagesansicht aus deinem Screenshot als auch für die Tagesliste gelten, die beim Antippen eines Tages in der Monatsansicht aufgeht?

Empfehlung: Ja, beide zeigen künftig Personen statt Kalendernamen. Widget, Termindetails und Aufgaben bleiben unverändert.

---

**Q2 – Welche Personen?** Sollen alle für dich sichtbaren Beteiligten des Termins erscheinen, unabhängig vom aktiven Personenfilter, auch wenn nur eine Person beteiligt ist?

Empfehlung: Ja. Der Filter bestimmt, welche Termine erscheinen, nicht welche Namen unter einem Termin stehen.

---

**Q3 – Status und Optionalität?** Soll beispielsweise `Lennart · Anne (optional)` erscheinen, ohne Zusage-, Offen- oder Absagekennzeichnung? Sollen dabei auch Personen mit Absage weiterhin angezeigt werden?

Empfehlung: Ja. Alle sichtbaren Beteiligten anzeigen und ausschließlich optionale Personen kennzeichnen. Pflichtpersonen erhalten keinen Zusatz.

---

**Q4 – Leere und lange Listen?** Soll die Personenzeile entfallen, wenn keine Beteiligten vorhanden oder deren Namen für dich nicht sichtbar sind, ohne Rückfall auf den Kalendernamen? Dürfen viele Namen mehrzeilig umbrechen?

Empfehlung: Ja, leere Zeile ausblenden und lange Listen vollständig umbrechen lassen.

Du kannst mit „1–4 ja“ bestätigen oder einzelne Punkte korrigieren. Danach halte ich das gemeinsame Verständnis für den Issue-Entwurf fest.

### Nutzer: A1 (Antwort auf Q1–Q4)

ja zu allem

</details>
