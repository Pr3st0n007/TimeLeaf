# Entwurf zur Prüfung: Private Terminnotiz ohne Beschreibung anzeigen

**Status:** auf GitHub veröffentlicht als [Issue #137](https://github.com/Pr3st0n007/TimeLeaf/issues/137). Die Review-Metadaten gehören nicht zum Issue-Body.

## Review-Metadaten (nicht Teil des Issue-Bodys)

- **Zielrepository:** `Pr3st0n007/TimeLeaf` (`https://github.com/Pr3st0n007/TimeLeaf`), beim Entwurf als **privat** verifiziert.
- **Vorgeschlagener Issue-Titel:** `Android: Private Terminnotiz auch ohne Terminbeschreibung anzeigen`
- **Codebasis:** Befunde beziehen sich auf Commit `e6106aac635531dec083f6ea5f42e1f2b6ef06c0` auf `create-first-release`; vor Umsetzung gegen den dann aktuellen Stand prüfen.
- **Arbeitsverzeichnis:** `GLOSSARY.md` war bereits geändert. Diese Änderungen wurden beibehalten; für dieses Interview kamen die Begriffe „Calendar Memo“ und „Private Event Note“ hinzu. Die Glossaränderungen sind lokal und nicht veröffentlicht. Dieser Issue-Entwurf ist ebenfalls lokal.
- **Verwandter lokaler Kontext:** `docs/issues/android-participation-sharing-menu-draft.md` ist ein unveröffentlichter Entwurf zu einem umfassenderen Menü-Redesign und dem Umzug der privaten Notiz. Er wird nicht mit diesem engeren Fehlerumfang zusammengeführt.
- **Originalmaterial:** Es wurden keine Screenshots oder weiteren Anhänge bereitgestellt. Die Originalnotiz enthält keine Namen oder Zugangsdaten; es sind keine Redaktionen vorgenommen worden.
- **Geplante Kommentare:** keine.

---

# Issue-Body

## Originalnotiz

> Ich finde keine möglichkeit
>      mehr eine private notiz zu hineterlassen

## Problem und Ziel

In der Android-Terminübersicht ist der Editor für die private Terminnotiz an die optionale Terminbeschreibung gekoppelt. Wenn ein Termin keine Beschreibung hat, wird der Editor nicht angezeigt. Dadurch kann für einen solchen Termin keine private Notiz angelegt werden; eine bereits gespeicherte private Notiz ist nach dem Entfernen der Beschreibung ebenfalls nicht mehr sichtbar.

Ziel ist, den Editor unabhängig von der Beschreibung an derselben Stelle im Detailfluss anzuzeigen. Bei fehlender Beschreibung soll dort ein leeres Eingabefeld zum Anlegen einer Notiz erscheinen. Eine vorhandene private Terminnotiz soll erhalten, sichtbar und bearbeitbar bleiben.

## Reproduktion

1. In der Android-App online einen Termin mit voller Sichtbarkeit und ohne Beschreibung öffnen.
2. In der Terminübersicht nach dem Bereich für die private Terminnotiz suchen.

**Ist:** Der Editor für die private Terminnotiz fehlt.

**Soll:** Die private Notizsektion erscheint an der Stelle der Beschreibung und bietet ein leeres Eingabefeld. Ist bereits eine private Notiz gespeichert, bleibt deren Inhalt dort sichtbar und bearbeitbar, auch wenn die Beschreibung entfernt wurde.

Diese Reproduktion und das erwartete Verhalten wurden im Interview bestätigt. [Q4/A4, Q5/A5, Q7/A7]

## Vorgeschlagenes Konzept und Umfang

- Die Anzeige des Editors wird von der optionalen Beschreibung entkoppelt. Eine vorhandene Beschreibung bleibt an ihrer bisherigen Stelle; die private Notizsektion folgt ihr. Ohne Beschreibung erscheint die Sektion an dieser Position, vor den Metadaten.
- Der Editor bleibt direkt in der Android-Terminübersicht. Es wird keine neue Navigation und kein zusätzlicher Einstieg eingeführt.
- Bestehendes Laden und Speichern, die explizite Speichern-Aktion und die 4.000-Zeichen-Grenze bleiben unverändert.
- Die bestehende Vertraulichkeit bleibt erhalten: Die private Terminnotiz ist nur für den jeweiligen Nutzer bestimmt und wird weiterhin nur bei voller Terminsicht und online angezeigt beziehungsweise bearbeitet.
- Der Umfang beschränkt sich auf die Android-Terminübersicht. Web und die gemeinsamen Kalendernotizen (Keep) bleiben unverändert. [Q1/A1, Q3/A3, Q6/A6]

## Lokale Codebefunde

Die folgenden Links verweisen auf den oben genannten Commit; sie sind keine Prüfung des aktuellen `main`.

- [`EventDetailScreen.kt`](https://github.com/Pr3st0n007/TimeLeaf/blob/e6106aac635531dec083f6ea5f42e1f2b6ef06c0/android/app/src/main/kotlin/com/timeleaf/ui/event/EventDetailScreen.kt#L630-L641) schützt private Details bei eingeschränkter Sichtbarkeit. Der Editor wird derzeit innerhalb des Blocks gerendert, der nur für eine nicht-leere Beschreibung ausgeführt wird. Das erklärt den bestätigten Fehler.
- [`EventDetailViewModel.kt`](https://github.com/Pr3st0n007/TimeLeaf/blob/e6106aac635531dec083f6ea5f42e1f2b6ef06c0/android/app/src/main/kotlin/com/timeleaf/ui/event/EventDetailViewModel.kt#L159) lädt die private Notiz bei voller Terminsicht. [`savePrivateNote`](https://github.com/Pr3st0n007/TimeLeaf/blob/e6106aac635531dec083f6ea5f42e1f2b6ef06c0/android/app/src/main/kotlin/com/timeleaf/ui/event/EventDetailViewModel.kt#L235) verwendet die bestehende Private-Note-API und prüft Sichtbarkeit, Online-Zustand und Nutzerzugehörigkeit.
- [`DesignRenderingTest.kt`](https://github.com/Pr3st0n007/TimeLeaf/blob/e6106aac635531dec083f6ea5f42e1f2b6ef06c0/android/app/src/test/kotlin/com/timeleaf/ui/design/DesignRenderingTest.kt#L2114-L2187) prüft bereits den Editor bei vorhandener Beschreibung sowie Speichern, Zeichenlimit, eingeschränkte Sichtbarkeit und Offline-Zustand. Der Test-Fixture-Termin hat eine Beschreibung; der hier gemeldete Fall ohne Beschreibung ist nicht abgedeckt.
- Der aktuelle `GLOSSARY.md` im Arbeitsverzeichnis ist lokal geändert und nicht auf GitHub veröffentlicht. Die dort ergänzten Begriffe unterscheiden private Terminnotizen von kalenderbezogenen, für akzeptierte Mitglieder sichtbaren Kalendernotizen.

## Begriffe — Glossar-Snapshot

Quelle: lokaler, nicht veröffentlichter Stand von `GLOSSARY.md`; deshalb gibt es dafür keinen Repository-Link.

> **Calendar Memo (Kalendernotiz)**: An unscheduled note associated with a calendar and visible to its accepted members.
>
> **Private Event Note (Private Terminnotiz)**: A note associated with one event and visible only to the individual user for whom it is stored. It is distinct from a calendar memo.

Ein ADR ist für diese eng begrenzte, reversible UI-Korrektur nicht erforderlich.

## Abwägungen, Annahmen und offene Fragen

- Die Sektion erscheint für berechtigte Termine auch ohne Beschreibung. So bleibt der bisherige Ort erhalten und eine neue Navigation wird vermieden.
- Die Korrektur ändert nicht, wann private Inhalte geladen oder angezeigt werden dürfen; die vorhandenen Datenschutzgrenzen bleiben bestehen.
- Das Interview bestätigt die Reproduktion, die Position des leeren Editors, die Erhaltung vorhandener Notizen und den Android-only-Umfang. Es sind keine fachlichen offenen Fragen übrig.
- Es wurden keine Screenshots bereitgestellt. Die visuelle Prüfung stützt sich daher auf die textlich bestätigten Anforderungen.

## Verifizierbare Abnahmekriterien

- [ ] Bei einem Android-Termin mit voller Sichtbarkeit und ohne Beschreibung erscheint online eine private Notizsektion an der Stelle der Beschreibung, vor den Metadaten.
- [ ] Bei einer neuen privaten Terminnotiz ist das Eingabefeld zunächst leer; bestehendes Speichern funktioniert weiterhin.
- [ ] Eine bereits gespeicherte private Terminnotiz bleibt sichtbar und bearbeitbar, wenn die Beschreibung leer ist oder entfernt wird.
- [ ] Die Darstellung und Bedienung bei vorhandener Beschreibung bleiben erhalten; die Notizsektion folgt weiterhin der Beschreibung.
- [ ] Die 4.000-Zeichen-Grenze und die bestehende explizite Speichern-Aktion bleiben unverändert.
- [ ] Bei eingeschränkter Terminsicht oder offline wird keine private Notiz angezeigt; vorhandene Datenschutz- und Sichtbarkeitsprüfungen bleiben wirksam.
- [ ] Web und gemeinsame Kalendernotizen/Keep werden nicht geändert.

## Prüfplan

1. Einen Compose-Renderingtest für einen Termin ohne Beschreibung ergänzen. Prüfen, dass der Editor mit leerer Notiz erscheint und eine Eingabe gespeichert werden kann.
2. Für denselben Fall eine vorhandene private Notiz prüfen, damit sie auch ohne Beschreibung angezeigt und bearbeitet werden kann.
3. Die bestehende Renderingprüfung für volle/eingeschränkte Sichtbarkeit und Offline-Zustand beibehalten beziehungsweise erweitern, um sicherzustellen, dass die Notiz bei eingeschränkter Sichtbarkeit oder offline nicht erscheint.
4. Die gezielten Android-Renderingtests und die betroffenen Unit-Tests ausführen.

## Vollständiges verfügbares Interviewprotokoll

Die Originalnotiz steht oben wörtlich. Nachfolgend stehen die sichtbaren fachlichen Fragen und Nutzerantworten in Reihenfolge. Es wurden keine Screenshots oder zusätzlichen Anhänge bereitgestellt.

<details>
<summary>Interviewfragen und Antworten</summary>

### Runde 1

**Assistent:**

**Interviewrunde 1 – aktueller Codebefund:** Ich unterscheide hier zwei Dinge: „Notizen“/Keep sind kalenderbezogene Notizen, die akzeptierte Kalender-Mitglieder sehen können. Die **private Terminnotiz** ist dagegen nur für dich sichtbar. Im aktuellen Android-Code wird diese private Notiz in der Terminübersicht nur dann eingefügt, wenn der Termin eine nicht-leere Beschreibung hat; ohne Beschreibung fehlt daher auch das Eingabefeld. Sie ist außerdem nur bei voller Sichtbarkeit und online verfügbar. Im Web liegt die private Notiz weiterhin im Bereich „Teilnahme und Freigaben“. Ein lokaler Entwurf zum Umzug dieser Notiz existiert bereits, ist aber nicht veröffentlicht und beschreibt einen älteren Code-Stand.

❓ **Q1 – Welche Notiz und Plattform meinst du?** Empfehlung: die private Notiz eines einzelnen Termins in der Android-App, nicht die gemeinsamen Keep-/Kalendernotizen. Bitte bestätige oder korrigiere und nenne die Plattform, auf der du sie nicht findest.

❓ **Q2 – Reproduktion:** Empfehlung: beschreibe den konkreten Ablauf, insbesondere ob der betroffene Android-Termin eine Beschreibung hat, ob du online bist und ob du volle Terminsicht hast. Was siehst du aktuell, und was erwartest du stattdessen? Falls es auf einer anderen Plattform passiert, nenne bitte die Stelle, an der du gesucht hast.

❓ **Q3 – Gewünschte Korrektur:** Empfehlung: wenn die private Terminnotiz gemeint ist, soll das Eingabefeld in der Android-Terminübersicht unabhängig davon erscheinen, ob der Termin eine Beschreibung hat; die Privatheit sowie die bestehende Online-/Sichtbarkeitsbeschränkung bleiben unverändert. Passt das, oder wünschst du eine andere Änderung (zum Beispiel nur einen leichter auffindbaren Einstieg)?

**Nutzer:**

- Q1: Private Notiz eines Termins in der Android-App.
- Q2: deine empfehlung
- Q3: Eingabefeld unabhängig von Terminbeschreibung in der Android-Terminübersicht zeigen; bestehende Privatheit und Beschränkungen beibehalten.

### Runde 2

**Assistent:**

**Interviewrunde 2 – Eingrenzung und Randfälle:** Der Begriff ist geklärt und im Glossar ergänzt: Eine **Private Terminnotiz** ist persönlich und ereignisbezogen; eine **Kalendernotiz** ist für akzeptierte Kalender-Mitglieder sichtbar. Der konkrete Codebefund ist, dass Android die private Notiz derzeit innerhalb des optionalen Beschreibungsblocks rendert. Fehlt die Beschreibung, fehlt somit auch der Editor. Die vorhandenen Renderingtests decken Privatheit, volle Sichtbarkeit und Offline-Zustand ab, aber nicht den Fall „keine Beschreibung“.

Deine Antwort „deine Empfehlung“ zu Q2 lässt offen, ob genau dieser Reproduktionsfall bei dir auftritt. Ich möchte das nicht als bestätigte Tatsache in einen Fehlerbericht übernehmen.

❓ **Q4 – Reproduktionsfall:** Tritt das Problem bei einem Android-Termin ohne Beschreibung auf, während du online bist und volle Terminsicht hast? Empfehlung: ja; dann passt der beobachtete Fehler zum Codepfad. Wenn nicht, beschreibe bitte den tatsächlichen Ablauf und was du stattdessen siehst.

➡️ Ja bestätigt meine Empfehlung.

❓ **Q5 – Editor bei fehlender Beschreibung:** Soll die Notizsektion trotzdem erscheinen, mit einem leeren Eingabefeld, damit du dort erstmals eine private Terminnotiz anlegen kannst? Empfehlung: ja; sie bleibt an der bisherigen Stelle im Detailfluss, direkt nach der optionalen Beschreibung beziehungsweise an deren Stelle und vor den Metadaten.

➡️ Ja bestätigt meine Empfehlung.

❓ **Q6 – Scope:** Soll die Korrektur ausschließlich die Android-Terminübersicht betreffen und die gemeinsame Kalendernotiz-/Keep-Funktion sowie das Webverhalten ausdrücklich unverändert lassen? Empfehlung: ja; der bestätigte Zweck ist die private Notiz eines einzelnen Termins in Android.

➡️ Ja bestätigt meine Empfehlung.

Bitte beantworte Q4–Q6. Danach prüfe ich die vollständigen Schritte und Abnahmekriterien mit dir, bevor ich das gemeinsame Verständnis festhalte oder den Issue-Entwurf erstelle.

**Nutzer:**

- Q4: Ja, genau dieser Fall.
- Q5: Ja, mit leerem Eingabefeld an der Stelle der fehlenden Beschreibung, vor den Metadaten.
- Q6: alles

### Runde 3

**Assistent:**

**Interviewrunde 3 – zwei offene Punkte:** Q4 bestätigt den konkreten Fehler: Android-Termin ohne Beschreibung, online und mit voller Terminsicht. Q5 bestätigt ein leeres Eingabefeld an der Stelle der fehlenden Beschreibung. Q6 hast du mit „alles“ beantwortet; das ist mehrdeutig, weil die empfohlene Korrektur nur Android betrifft.

❓ **Q6 – Bedeutung von „alles“:** Meinst du, dass die Änderung auch Web und gemeinsame Kalendernotizen/Keep umfassen soll, oder meinst du alle nötigen Arbeiten innerhalb der Android-Korrektur? Empfehlung: nur die Android-Terminübersicht ändern; Web und Keep unverändert lassen.

➡️ Ja bestätigt meine Empfehlung.

❓ **Q7 – Bereits gespeicherte private Notiz:** Falls ein Termin schon eine private Terminnotiz hat und seine Beschreibung später leer wird oder entfernt wird, soll die Notiz dort weiterhin angezeigt und bearbeitbar bleiben? Empfehlung: ja; die Sichtbarkeit des Felds hängt nicht mehr von der Beschreibung ab, und der gespeicherte Notiztext darf nicht verloren gehen.

➡️ Ja bestätigt meine Empfehlung.

Bitte beantworte beide Punkte. Danach fasse ich Reproduktion, Sollverhalten und überprüfbare Kriterien zur Bestätigung zusammen.

**Nutzer:**

- Q6: deine empfehlung
- Q7: deine empfehlung

### Runde 4

**Assistent:**

**Interviewrunde 4 – gemeinsames Verständnis bestätigen:**

- **Originalnotiz:** „Ich finde keine möglichkeit
     mehr eine private notiz zu hineterlassen“.
- **Betroffene Funktion:** die private Terminnotiz in der Android-Terminübersicht; nicht die kalenderweit sichtbaren Keep-/Kalendernotizen.
- **Reproduktion:** Ein Android-Termin ohne Beschreibung wird online bei voller Terminsicht geöffnet. Die private Notiz fehlt dort. Der aktuelle Code platziert den Editor innerhalb der optionalen Beschreibung und lässt ihn deshalb aus, wenn die Beschreibung leer ist.
- **Sollverhalten:** Der Editor steht an der Stelle der Beschreibung (vor den Metadaten) auch dann zur Verfügung, wenn keine Beschreibung vorhanden ist. Bei einer neuen Notiz ist das Eingabefeld leer; eine bereits gespeicherte private Notiz bleibt nach Entfernen der Beschreibung sichtbar und bearbeitbar.
- **Grenzen:** Nur Android-Terminübersicht; Web und Keep unverändert. Die bestehende Vertraulichkeit, Sichtbarkeits-/Online-Beschränkung, Speichern-Interaktion und 4.000-Zeichen-Grenze bleiben unverändert.
- **Prüfung:** Compose-Renderingtest für einen Termin ohne Beschreibung mit leerer und vorhandener privater Notiz; prüfen, dass der Editor erscheint und Speichern weiter funktioniert. Bestehende Tests für eingeschränkte Sichtbarkeit und Offline-Zustand bleiben als Datenschutz-Regression erhalten.
- **Dokumentation:** Ich habe die Glossarbegriffe „Kalendernotiz“ und „Private Terminnotiz“ ergänzt, ohne deine bereits vorhandenen Glossaränderungen zu entfernen.

❓ **Q8 – Bestätigung des gemeinsamen Verständnisses:** Ist diese Zusammenfassung vollständig und richtig? Empfehlung: ja; danach erstelle ich den vollständigen Issue-Entwurf mit Originalnotiz, Befunden, Kriterien und vollständigem verfügbarem Interviewtranskript. Das ist noch keine Freigabe zur Veröffentlichung, Implementierung oder Schließung.

**Nutzer:**

- Gemeinsames Verständnis: `true`

</details>

**Veröffentlichung:** Issue #137 wurde nach Freigabe des Entwurfs und des privaten Zielrepositorys veröffentlicht. Die Freigabe autorisiert weder Implementierung noch Issue-Schließung.
