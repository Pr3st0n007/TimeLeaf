# Entwurf zur Prüfung: Android-Menü „Teilnahme und Freigaben“

**Status:** lokaler Entwurf, nicht auf GitHub veröffentlicht. Die Review-Metadaten am Anfang dieses Dokuments gehören nicht zum Issue-Body.

## Review-Metadaten (nicht Teil des Issue-Bodys)

- **Zielrepository:** `Pr3st0n007/TimeLeaf`, als **privat** verifiziert.
- **Vorgeschlagener Issue-Titel:** `Android: Teilnahme- und Freigabemenü überarbeiten; private Notiz in die Terminübersicht verschieben`
- **Technischer Stand:** Befunde und Links beziehen sich auf Commit `02433e64ceff63a04203f35a97e390474d8020d3` auf `create-first-release`. Der aktuelle Remote-Stand von `main` ist `80b36526d56138eaed7be8ea43aa106ed7c22943`; die Codebefunde sind vor einer Umsetzung gegen den dann aktuellen Stand zu prüfen.
- **Lokaler Arbeitsstand:** Im Arbeitsverzeichnis sind `EventDetailScreen.kt` und `docs/issues/android-warning-baseline-2026-11-14.md` geändert. Beide Änderungen wurden von diesem Task nicht erstellt oder bearbeitet und bleiben außerhalb des Issue-Umfangs. Der Diff in `EventDetailScreen.kt` betrifft einen Kommentarlisten-Bereich, nicht die hier referenzierten Notiz-/Übersichtsbereiche.
- **Screenshots:** Zwei Screenshots wurden in der Unterhaltung bereitgestellt. Sie werden hier beschrieben, aber nicht eingebettet. Darin sichtbare Vornamen werden im Issue-Text nicht wiederholt. Vor einer Veröffentlichung ist noch zu entscheiden, ob die Bilder redigiert angehängt oder weggelassen werden.
- **Kommentare:** keine zusätzlichen Issue-Kommentare geplant; das verfügbare Interview passt in den Issue-Body.

---

# Issue-Body

## Originalnotiz

> Teilnehmende & Freigaben menü ist extrem häßlich

Zusätzlich wurden zwei Android-Screenshots im dunklen Design bereitgestellt. Sie zeigen das Vollbildmenü „Teilnahme und Freigaben“: Teilnehmendenzeilen mit unterschiedlich dargestellten Antworten, Einladungsbereich, Freigabeeinstellungen und die private Notiz. Die Screenshots werden in diesem Entwurf nicht eingebettet; Personenbezeichnungen wurden in der Beschreibung weggelassen.

## Problem und Ziel

Das Android-Vollbildmenü bündelt Teilnehmenden, Einladungen, personenbezogene Zugriffsregeln und eine private Notiz in einer langen, visuell wenig gegliederten Ansicht. Die Screenshots zeigen große Abstände und Trennlinien, uneinheitliche Teilnehmerzeilen sowie generische Freigabebeschriftungen. Die private Notiz ist zusätzlich in diesem Verwaltungsmenü untergebracht, obwohl sie zur persönlichen Terminübersicht gehört.

Ziel ist eine kompaktere, leichter scannbare Gestaltung im vorhandenen Material-3-Stil. Die private Notiz soll aus dem Menü „Teilnahme und Freigaben“ in die Android-Terminübersicht umziehen und dort direkt bearbeitbar sein. Bestehende Funktionen, Berechtigungen und die persönliche Vertraulichkeit der Notiz bleiben erhalten.

### So lässt sich der aktuelle Zustand nachvollziehen

1. In der Android-App einen Termin mit vollständiger Sichtbarkeit öffnen.
2. In der Terminübersicht „Teilnahme und Freigaben“ öffnen.
3. Teilnehmendenzeilen mit änderbarer und nicht änderbarer Antwort sowie den Einladungs- und Freigabebereich vergleichen.
4. Nach unten scrollen: Die private Notiz erscheint derzeit am Ende dieses Menüs.

**Ist:** Abschnitte und Steuerelemente wirken uneinheitlich und weit auseinandergezogen. Eine Antwort kann als Auswahlfeld erscheinen, während eine andere als einfacher Text dargestellt wird. Die Notiz beansprucht zusätzlich Platz im selben langen Verwaltungsmenü.

**Soll:** Kompakte, klar gruppierte Bereiche mit gleichmäßig aufgebauten Teilnehmerzeilen; verständliche personenbezogene Zugriffsregeln; die private Notiz liegt als eigene Sektion in der Terminübersicht statt im Freigabemenü.

## Bestätigtes Konzept und Umfang

- Das Vollbildmenü mit Schließen oben bleibt bestehen; Material 3 wird verfeinert, nicht ersetzt. Abschnitte werden durch klare Hierarchie, konsistente Abstände und dezente Gruppierung unterschieden. Es kommen keine einklappbaren Bereiche oder zusätzlichen Bedienungsschritte hinzu.
- Reihenfolge im Menü: **Teilnehmende und Einladungen → personenbezogene Zugriffsrechte**.
- Teilnehmendenzeilen erhalten eine einheitliche Ausrichtung für Name und Antwort. Optionalität bleibt vom Antwortstatus getrennt. Nur eine tatsächlich änderbare Antwort zeigt einen Auswahlhinweis.
- Bei editierbaren Teilnehmenden kann die zusätzliche Anzeige „Erforderlich“ entfallen, wenn die sichtbare „Optional“-Checkbox denselben Zustand bereits vermittelt. Bei nicht editierbaren Teilnehmenden bleibt die explizite erforderliche/optionale Information sichtbar.
- Die Bezeichnungen für Zugriffsregeln dürfen präzisiert werden. Die unten aufgeführten Texte sind Vorschläge zur Prüfung, keine bereits endgültig freigegebenen UI-Texte.
- Der komplette private-Notiz-Bereich — Hinweis, Eingabefeld und Speichern — wird aus dem Vollbildmenü entfernt und in die Terminübersicht verschoben. Dort ist er eine eigene, direkt bearbeitbare Sektion nahe der Beschreibung.
- Die Notiz bleibt ausschließlich für den aktuellen Nutzer sichtbar. Sie wird wie bisher nur bei vollständiger Terminsicht dargestellt und gespeichert. Die bestehende 4.000-Zeichen-Grenze und das Speichern über die vorhandene API bleiben erhalten. Es wird keine neue Offline-Funktion eingeführt.
- Hell- und Dunkeldarstellung, schmale Displays und vergrößerte Schrift gehören zur visuellen Abnahme.

### Vorläufige Beschriftungsvorschläge

Die aktuelle UI verwendet „Freigaben und Privatsphäre“, „Standardfreigaben“ und „Freigabe für“. Im Code ist „Standardfreigaben“ keine globale Konfiguration: Bei fehlender individueller Regel gelten die bereits wirksamen Rechte; als Auswahlwert bedeutet es, die bestehende Regel zu übernehmen. Vorschläge, die im Issue-Review noch geprüft werden sollen:

- Für den Menübereich „Teilnahme und Zugriffsrechte“ statt „Teilnahme und Freigaben“.
- Für die Personenauswahl „Berechtigungen für“ oder „Rechte festlegen für“ statt „Freigabe für“.
- Für den geerbten Wert „Bestehende Rechte übernehmen“ statt „Standardfreigaben“.
- Für den leeren Zustand eine eindeutige Aussage wie „Keine individuellen Rechte festgelegt“.

Die konkrete deutsche Wortwahl und die entsprechenden englischen und spanischen Übersetzungen sind vor der Umsetzung abzustimmen.

## Lokale Codebefunde

Die Befunde wurden lokal geprüft und sind auf den oben genannten Commit gepinnt; sie sind nicht als Prüfung des aktuellen `main` zu verstehen.

- [`EventCollaborationDialog.kt`](https://github.com/Pr3st0n007/TimeLeaf/blob/02433e64ceff63a04203f35a97e390474d8020d3/android/app/src/main/kotlin/com/timeleaf/ui/event/EventCollaborationDialog.kt) enthält den scrollenden Vollbilddialog. Er zeigt Teilnehmendenstatus, optionale Teilnahme, Einladungen, Zugriffsregeln und den privaten Notizeditor. Der Notizeditor begrenzt Eingaben auf 4.000 Zeichen und speichert über `setEventNote`.
- [`EventDetailScreen.kt`](https://github.com/Pr3st0n007/TimeLeaf/blob/02433e64ceff63a04203f35a97e390474d8020d3/android/app/src/main/kotlin/com/timeleaf/ui/event/EventDetailScreen.kt) ist die Terminübersicht. Sie zeigt Beschreibung und Metadaten; die private Notiz wird dort derzeit nicht dargestellt. Bei eingeschränkter Sichtbarkeit werden private Termindetails nicht gerendert.
- [`ApiClient.kt`](https://github.com/Pr3st0n007/TimeLeaf/blob/02433e64ceff63a04203f35a97e390474d8020d3/android/app/src/main/kotlin/com/timeleaf/data/network/ApiClient.kt) enthält `EventDto.privateNote`. [`EventDetailViewModel.kt`](https://github.com/Pr3st0n007/TimeLeaf/blob/02433e64ceff63a04203f35a97e390474d8020d3/android/app/src/main/kotlin/com/timeleaf/ui/event/EventDetailViewModel.kt) übernimmt das DTO in Room; das aktuelle Event-/Room-Modell enthält die private Notiz jedoch nicht. Der Umzug muss daher die Notiz sicher im Detailbildschirm verfügbar machen, ohne sie versehentlich als allgemein sichtbares oder veraltetes Eventfeld zu persistieren.
- [`event-access.repo.ts`](https://github.com/Pr3st0n007/TimeLeaf/blob/02433e64ceff63a04203f35a97e390474d8020d3/packages/backend/src/events/event-access.repo.ts) speichert die Notiz je Person in `event_permissions`; die Eventantwort liefert die Notiz des jeweiligen Nutzers. Ein Backend-Vertragswechsel ist für das bestätigte Konzept nicht vorgesehen.
- [`event.schema.ts`](https://github.com/Pr3st0n007/TimeLeaf/blob/02433e64ceff63a04203f35a97e390474d8020d3/packages/shared/src/schemas/event.schema.ts) und Migration [`016_attendees_required_by_default.sql`](https://github.com/Pr3st0n007/TimeLeaf/blob/02433e64ceff63a04203f35a97e390474d8020d3/packages/backend/src/db/migrations/016_attendees_required_by_default.sql) bestätigen, dass Optionalität separat von der Antwort geführt wird und neue Teilnehmende standardmäßig erforderlich sind.
- [`DesignRenderingTest.kt`](https://github.com/Pr3st0n007/TimeLeaf/blob/02433e64ceff63a04203f35a97e390474d8020d3/android/app/src/test/kotlin/com/timeleaf/ui/design/DesignRenderingTest.kt) deckt bereits Terminübersicht, eingeschränkte Sichtbarkeit, Textüberlauf, größere Schrift und schmale Breiten ab. Ein gezielter Test des neuen privaten Notizflusses ist dort noch zu ergänzen.

## Begriffe — Glossar-Snapshot

Quelle: [`GLOSSARY.md`](https://github.com/Pr3st0n007/TimeLeaf/blob/02433e64ceff63a04203f35a97e390474d8020d3/GLOSSARY.md), zum Prüfzeitpunkt im geprüften Commit vorhanden. Der Link verweist auf diesen Commit, nicht auf den aktuellen `main`-Stand.

> **Event Participant (Beteiligte Person)**: A person assigned to an event, independently of whether their response is pending, accepted, or declined. Calendar membership alone does not make someone an event participant.
>
> **Optional Participant (Optionale beteiligte Person)**: An event participant whose participation is not required. Optionality is separate from the participant's response status.
>
> **Response Status (Teilnahmestatus)**: A participant's pending response, acceptance, or decline of an event. This does not determine whether their participation is optional or required.

Diese Begriffe bedeuten, dass „optional/erforderlich“ nicht mit „zugesagt/ausstehend/abgelehnt“ zusammengelegt werden darf. Ein ADR ist für diese reversible UI-Änderung nicht erforderlich.

## Abwägungen und offene Punkte

- Das Vollbildmenü bleibt erhalten, statt für eine visuelle Verbesserung die Navigation zu ändern.
- Gruppierte Flächen und kompaktere Abstände sollen Hierarchie schaffen, ohne zusätzliche Kartenrahmen, Trennlinien oder Scroll-Länge unnötig zu vermehren.
- Die private Notiz passt fachlich besser in die persönliche Terminübersicht. Sie wird dort inline bearbeitet; ein separates Dialog-/Bearbeitungsmenü würde eine neue Interaktion einführen.
- Die konkrete Beschriftung bleibt bis zur Prüfung des Issue-Entwurfs ein Vorschlag. Bei der Umsetzung sind alle unterstützten Übersetzungen zu aktualisieren.
- Screenshots sind in diesem Entwurf beschrieben, nicht angehängt. Eine Veröffentlichung mit Bildern benötigt eine separate Entscheidung zur Redaktion der darin sichtbaren Vornamen.
- Die Implementierung muss den privaten Notizinhalt aus eingeschränkten oder veralteten lokalen Zuständen fernhalten. Das bestehende online-only Verhalten wird beibehalten; Offline-Speicherung ist ausdrücklich nicht Teil dieses Issues.

## Verifizierbare Abnahmekriterien

- [ ] Das Menü bleibt ein Vollbildmenü mit Schließen oben und verwendet weiter das vorhandene Material-3-Design.
- [ ] Teilnehmende, Einladungen und personenbezogene Zugriffsrechte sind kompakt und klar gruppiert; die Reihenfolge ist Teilnehmende/Einladungen vor Zugriffsrechten.
- [ ] Teilnehmendenzeilen sind bei änderbaren und nicht änderbaren Antworten gleichmäßig ausgerichtet. Nur änderbare Antworten zeigen einen Auswahlhinweis; Antwortstatus und Optionalität bleiben getrennt.
- [ ] Berechtigungen zum Ändern von Antworten, Einladen, Sichtbarkeit und Bearbeitungsrechten bleiben unverändert.
- [ ] Bei editierbaren Teilnehmenden wird die redundante „Erforderlich“-Anzeige nicht zusätzlich zur sichtbaren Optional-Checkbox gezeigt. Bei nicht editierbaren Teilnehmenden bleibt die Information zu erforderlich/optional verständlich.
- [ ] Der Freigabebereich unterscheidet verständlich zwischen personenbezogener Regel und übernommenen Rechten; der endgültige Wortlaut ist in Deutsch, Englisch und Spanisch abgestimmt.
- [ ] Der private-Notiz-Bereich erscheint nicht mehr im Vollbildmenü. Die Terminübersicht bietet nahe der Beschreibung eine eigene Sektion mit Hinweis, Eingabefeld und Speichern.
- [ ] Die private Notiz bleibt pro Nutzer privat, nur bei voller Terminsicht sichtbar und inline editierbar. Speichern und die 4.000-Zeichen-Grenze funktionieren wie zuvor.
- [ ] Eine eingeschränkte Sichtbarkeit oder ein veralteter Cache kann die private Notiz nicht offenlegen. Das Verhalten bleibt online-only; es wird keine Offline-Notizpersistenz ergänzt.
- [ ] Darstellung und Bedienung werden in hellem und dunklem Design, bei 360 dp Breite sowie mit vergrößerter Schrift geprüft. Texte und Aktionen überlappen nicht oder werden abgeschnitten; Bedienelemente und Screenreader-Semantik bleiben verständlich.
- [ ] Bestehende Teilnehmenden-, Einladungs-, Berechtigungs- und eingeschränkte-Sichtbarkeit-Funktionen bleiben erhalten. Es gibt keine Änderung an Web, Backend-Vertrag oder anderen Android-Ansichten.

## Prüfplan

1. Compose-Renderingtests für das Vollbildmenü mit Teilnehmenden, leeren/befüllten Einladungen, geerbten und individuellen Rechten sowie änderbaren/nicht änderbaren Antworten ergänzen.
2. Renderingtests für die private Notiz in der Terminübersicht ergänzen: leer, befüllt, Eingabegrenze, Speichern, Fehlerzustand und kein Auftauchen im Vollbildmenü.
3. Tests für volle und eingeschränkte Terminsicht erweitern. Insbesondere sicherstellen, dass eine private Notiz weder aus einem alten Cache noch bei `busy`/`title`/`none` sichtbar wird.
4. Geänderte UI in hellem/dunklem Design, bei 360 dp und größerer Schrift (mindestens die im bestehenden Renderingtest verwendete 1,3-Skalierung) auf Layout, Überlauf und erreichbare Aktionen prüfen.
5. Bestehende Antworten, Optionalität, Einladungen, Sichtbarkeits- und Bearbeitungsrechte als Regression prüfen.
6. Gezielte Android-Unit-/Compose-Tests und Kotlin-Kompilierung ausführen. In diesem Interview wurden keine Tests ausgeführt und keine Implementierungsdateien geändert.

## Vollständiges verfügbares Interviewprotokoll

Die folgenden Fragen und Antworten stammen aus dieser Unterhaltung und sind in ihrer Reihenfolge dokumentiert. Leere optionale Freitextfelder wurden als leer wiedergegeben. Die Screenshots gehören zur Originalnotiz; sie sind hier nicht eingebettet.

<details>
<summary>Interviewfragen und Antworten</summary>

### Runde 1

**Assistent:**

❓ **Q1 – Was wirkt hässlich?** In den Screenshots sehe ich mehrere mögliche Ursachen. Bitte markiere alles, was dich stört; gern ergänzen. Empfehlung: die konkreten Hauptprobleme benennen, damit das Redesign nicht nur andere Farben bekommt.

❓ **Q2 – Wie weit darf der Umbau gehen?** Empfehlung: alle gezeigten Bereiche (Teilnehmende, Freigaben/Privatsphäre und private Notiz) visuell neu ordnen, aber Funktionen, Berechtigungen und Verhalten unverändert lassen.

❓ **Q3 – Darstellungsform:** Soll es weiterhin ein Vollbild-Menü mit Schließen oben sein? Empfehlung: ja, zunächst die bestehende Form verbessern; ein Wechsel zu Bottom Sheet oder eigenständigem Bildschirm wäre ein größerer Navigationswechsel.

❓ **Q4 – Gestaltungsrichtung:** Empfehlung: TimeLeafs vorhandenes Material-3-Design beibehalten, aber klare Abschnittshierarchie, konsistente Abstände und zusammengehörige, gut erkennbare Steuerelemente verwenden. Falls du eine konkrete Stilvorstellung oder Referenz hast, nenne sie bitte.

Bitte beantworte die vier Felder; „Sonstiges“ und eigene Formulierungen sind möglich.

**Nutzer:**

- Q1: Abstände/Leerraum und hohe Scroll-Länge; Abschnittshierarchie oder Reihenfolge; uneinheitliche Darstellung der Personen/Antworten und Steuerelemente; zu viele Linien, Rahmen, Labels oder Text; Freigabe-/Berechtigungsfelder sind schwer verständlich; private Notiz ist schlecht in den Ablauf integriert; Farben/Kontrast, besonders im dunklen Design.
- Q2: Nur visuell; bestehende Funktionen und Verhalten erhalten.
- Q3: Vollbild-Menü beibehalten.
- Q4: Material 3 beibehalten und verfeinern.
- Zusätzliche Hinweise: leer.

### Runde 2

**Assistent:**

❓ **Q5 – Teilnehmenden-Darstellung:** Der Code zeigt bei änderbaren Antworten ein Auswahlfeld, bei anderen nur Text. Empfehlung: Personen als kompakte, gleich aufgebaute Zeilen darstellen: Name und „optional“ klar zugeordnet, Antwort darunter an derselben Stelle; ein Auswahlhinweis nur dort, wo die Antwort tatsächlich geändert werden darf. Passt das?

❓ **Q6 – Gruppierung:** Empfehlung: Teilnehmende, Freigaben und private Notiz als klar getrennte, dezente Material-3-Gruppen gestalten, aber ohne aufklappbare Bereiche oder neue Schritte. So wird die Hierarchie sichtbar, ohne die bestehende Bedienung zu ändern.

❓ **Q7 – Beschriftungen:** Der Freigabebereich hat unter anderem die Texte „Standardfreigaben“ und „Freigabe für“. Stört dich auch die Wortwahl, oder geht es nur um deren visuelle Anordnung? Empfehlung: Begriffe nur dann ändern, wenn sie für dich tatsächlich unklar sind; Bedeutungen wie Sichtbarkeit/Bearbeitungsrecht bleiben in jedem Fall gleich.

❓ **Q8 – Inhalte und Dichte:** Empfehlung: alle vorhandenen Informationen und Aktionen behalten, aber redundante Abstände und Rahmen reduzieren. Keine Inhalte/Funktionen ausblenden, entfernen oder hinter Einklappen verstecken. Ist das richtig?

❓ **Q9 – Visuelle Abnahme:** Empfehlung: das Menü im hellen und dunklen Design sowie bei schmaler Breite und vergrößerter Schrift prüfen; alle Bedienelemente bleiben verständlich und gut erreichbar. Hast du konkrete Mindestanforderungen oder Geräte, die wir berücksichtigen sollen?

**Nutzer:**

- Q5: Ja, so umsetzen.
- Q6: Ja, dezente Gruppen ohne neue Interaktionen.
- Q7: Unklare Formulierungen dürfen präzisiert werden; Vorschläge abstimmen.
- Q8: Unwichtige Hinweise dürfen gekürzt/visuell zurückgenommen werden.
- Q9: Ja; keine konkreten Gerätevorgaben.

### Runde 3

**Assistent:**

❓ **Q10 – Freigabe-Begriffe:** Im Code gibt es keine globale „Standardfreigabe“: Ohne individuelle Regel gelten die bereits wirksamen Rechte; im Auswahlfeld bedeutet der Standardwert ebenfalls „übernehmen“. Empfehlung: diesen Unterschied sichtbar und sprachlich klar machen (z. B. „Rechte übernehmen“ statt „Standardfreigaben“ und eine eindeutig personenbezogene Bezeichnung statt „Freigabe für“). Sollen solche präziseren deutschen Beschriftungen als Vorschlag in den Issue-Entwurf aufgenommen werden? Die endgültigen Texte würden dort noch von dir geprüft.

❓ **Q11 – Redundante Pflicht-Markierung:** Bei änderbaren Teilnehmenden zeigen Checkbox und Label „Optional“ bereits den Zustand; darunter steht zusätzlich „Erforderlich“, wenn die Checkbox aus ist. Empfehlung: diese doppelte Anzeige dort visuell weglassen, „Erforderlich“ aber weiterhin bei nicht änderbaren Teilnehmenden zeigen. Die Unterscheidung erforderlich/optional und die Bedienung bleiben erhalten. Passt das?

❓ **Q12 – Reihenfolge:** Empfehlung: Teilnehmende und Einladen zuerst, danach personenbezogene Zugriffsrechte, zuletzt die private Notiz. Abschnitte klar gruppieren, aber ohne Einklappen und ohne neue Schritte. Soll diese Reihenfolge im Entwurf festgehalten werden?

**Nutzer:**

- Q10: Ja, präzisere Beschriftungen vorschlagen.
- Q11: Ja, Redundanz so reduzieren.
- Q12: Ja, diese Reihenfolge.

**Nutzer (Ergänzung):**

> private notiz sollte in die terminübersicht verschoben werden.

### Runde 4

**Assistent:**

❓ **Q13 – Was wird verschoben?** Soll der ganze private-Notiz-Bereich (Überschrift, Hinweis „Nur für dich sichtbar“, Eingabefeld und Speichern) aus „Teilnahme und Freigaben“ in die Android-Terminübersicht wechseln, sodass er im Freigaben-Menü nicht mehr erscheint? Empfehlung: ja, ohne die bestehende Speicherfunktion zu ändern.

❓ **Q14 – Darstellung in der Terminübersicht:** Soll die Notiz dort direkt bearbeitbar sein, oder zunächst nur als Text erscheinen und über „Bearbeiten“ geöffnet werden? Empfehlung: direkt bearbeitbar wie bisher, damit keine neue Interaktion nötig wird; bei leerer Notiz bleibt ein kompaktes Eingabefeld verfügbar, damit man eine Notiz anlegen kann.

❓ **Q15 – Platzierung und Sichtbarkeit:** Empfehlung: als eigene, klar als privat markierte Sektion in der Terminübersicht nahe der Beschreibung; weiterhin nur für die angemeldete Person sichtbar und – wie im bisherigen Menü – nur anzeigen, wenn die Terminsicht vollständig ist. Passt das? Wenn du eine andere Stelle meinst, beschreibe sie bitte.

**Nutzer:**

- Q13: Ja, den ganzen Bereich verschieben.
- Q14: Direkt bearbeitbar wie bisher.
- Q15: Ja, so platzieren und beschränken.

### Gemeinsames Verständnis

**Assistent:**

**Gemeinsames Verständnis – bitte prüfen**

- Ziel ist ein visuelles Redesign des Android-Vollbildmenüs „Teilnahme und Freigaben“ im bestehenden Material-3-Stil. Vollbildform und Schließen oben bleiben; Abschnitte werden kompakter und klar gruppiert, ohne Einklappen oder neue Schritte.
- Teilnehmende und Einladungen stehen zuerst, danach personenbezogene Zugriffsrechte. Zeilen sind gleichmäßig aufgebaut; Antwortstatus und Optionalität bleiben getrennte Informationen. Nur änderbare Antworten zeigen einen Auswahlhinweis. Bei editierbaren Personen kann die zusätzliche Anzeige „Erforderlich“ entfallen, wenn die Option „Optional“ den Zustand bereits ausdrückt; bei nicht editierbaren Personen bleibt sie.
- Beschriftungen für personenbezogene Rechte und übernommene Rechte dürfen klarer vorgeschlagen werden. Ich lege konkrete Textvorschläge in den Issue-Entwurf, statt sie jetzt endgültig festzuschreiben; die Bedeutungen und Rechte bleiben unverändert.
- Der komplette private-Notiz-Bereich (Hinweis, Eingabe und Speichern) wandert aus dem Vollbildmenü in die Android-Terminübersicht, als direkt bearbeitbare eigene Sektion nahe der Beschreibung. Sie bleibt nur für den aktuellen Nutzer sichtbar und wird – wie bisher – nur bei voller Terminsicht angezeigt.
- Bestehendes Speichern und die 4.000-Zeichen-Grenze bleiben gleich. Die UI-Änderung ändert weder Backend-Vertrag noch Teilnehmenden-/Freigabefunktionen. Abnahme berücksichtigt hell/dunkel, schmale Displays und vergrößerte Schrift.
- Hinweis: `EventDto` enthält die persönliche Notiz, aber das Room-Eventmodell speichert sie derzeit nicht. Ich empfehle, für dieses Issue keine Offline-Speicherung oder neue Offline-Funktion einzuführen und das aktuelle online-only Verhalten beizubehalten. Die Implementierung muss außerdem verhindern, dass private Daten aus einem Cache bei eingeschränkter Sichtbarkeit erscheinen.

Die ursprüngliche Notiz bleibt exakt „Teilnehmende & Freigaben menü ist extrem häßlich“. Die Screenshots werden im späteren Entwurf beschrieben; vor Veröffentlichung frage ich dich separat, ob der im Screenshot sichtbare Vorname entfernt werden soll. Noch wird nichts implementiert oder auf GitHub veröffentlicht.

Bestätigst du dieses Verständnis, insbesondere das Beibehalten von online-only für die private Notiz? Wenn nicht, nenne bitte die Korrekturen.

**Nutzer:**

- Gemeinsames Verständnis bestätigen: Ja.
- Korrekturen oder offene Anforderungen: leer.

</details>
