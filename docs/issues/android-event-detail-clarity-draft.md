# Android: Teilnahmestatus und Reaktionen in der Terminansicht klarer gestalten

## Originalnotiz

> Das "Zugesagt" sieht etwasa deplaziert aus. Generell ist das Menü ein bisschen unübersichtlich (ein kreis mit + für reaktionen)

Zur Notiz wurden zwei Screenshots der Android-Terminansicht bereitgestellt. Sie zeigen unterschiedlich ausgerichtete Teilnahmestatus sowie einen alleinstehenden Plus-Knopf und die geöffnete Reaktionsauswahl. Die Bilder sind nur im ursprünglichen Gespräch verfügbar und diesem Entwurf nicht beigefügt. Eine spätere unabhängige Prüfung der Bilder erfordert deren erneute Bereitstellung; die textlichen Entscheidungen sind unten vollständig dokumentiert.

Später ergänzte der Nutzer mit einem weiteren Screenshot:

> der terminstatus wird auch nicht benötigt:

Dieser Screenshot zeigt die separate Zeile „Terminstatus: Bestätigt“ unter dem Titel. Auch dieses Bild ist nicht beigefügt.

In einer späteren Unterhaltung wurde dieselbe Stelle erneut angesprochen und mit einem Screenshot belegt:

> Das teilnehmende menü siieht doof aus

Gemeint ist laut Interview der Abschnitt „Teilnehmende“ in der Android-Terminansicht, nicht das separate Vollbildmenü „Teilnahme und Freigaben“. Dieser Screenshot zeigt Teilnehmende mit unterschiedlich wirkenden Antwortdarstellungen, große Abstände, dominante Initialenkreise, eine unklare Zuordnung von Name und Status sowie die Zusammenfassung der Antworten. Personenbezeichnungen und das Bild selbst werden im Entwurf nicht wiederholt bzw. eingebettet.

## Problem und Ziel

Die Teilnahmestatus wirken uneinheitlich positioniert. Der alleinstehende Plus-Knopf erklärt visuell nicht, dass er Reaktionen öffnet. Die Terminansicht soll klar gegliedert werden, ohne Funktionen oder Berechtigungen zu verändern.

### Reproduktion

1. In Android einen vollständig sichtbaren Termin mit mindestens einer selbst verwaltbaren und einer nicht selbst verwaltbaren beteiligten Person öffnen.
2. Die Statusdarstellungen unter den Namen vergleichen.
3. Zum Reaktionsbereich vor den Kommentaren scrollen, insbesondere wenn noch keine Reaktionen vorliegen.
4. Den Plus-Knopf antippen: Die Reaktionsauswahl öffnet sich.

Ist: Änderbare Antworten erscheinen mit einer eigenen Dropdown-Zeile und Pfeil, andere als Text ohne Pfeil; bei schmalen Displays werden diese Unterschiede in hohe, uneinheitliche Zeilen übertragen. Initialenkreise und Freiräume dominieren gegenüber Name und Antwort, die Zuordnung wirkt lose. Der Reaktionseinstieg ist ein alleinstehendes Plus.

Soll: Kompakte, einheitlich aufgebaute Personenzeilen mit erkennbarem Auswahlhinweis nur bei änderbaren Antworten; die Zusammenfassung bleibt dezent erhalten. Der Abschnitt wirkt als offene Liste statt als eigene Karte. Zusätzlich wird der Reaktionseinstieg eindeutig und zugeordnet dargestellt.

Die technische Erklärung ist eine aus dem lokalen Code abgeleitete Layout-Hypothese, keine durch einen neuen Gerätelauf bestätigte Diagnose. Geräteversion und ursprüngliche App-Version wurden nicht erhoben.

## Bestätigtes Konzept

- Jede Person erhält eine kompakte Zeile: Initialenkreis von etwa 28 dp links, Name darüber und der Teilnahmestatus direkt darunter in gleicher Ausrichtung. „Optional“ bleibt als eigene, visuell schwächere Information erhalten. [Q1/A1, Q6/A2, ergänzende Q6/A6]
- Die bereits bestehende Zusammenfassung der Antworten bleibt als eine kompakte, schwächere Zeile unter der Überschrift erhalten. Sie ersetzt nicht die Statusangaben der einzelnen Personen. [Ergänzende Q4/A4]
- Änderbare Antworten erhalten einen kleinen Pfeil direkt am Status und die gesamte Personenzeile bleibt mindestens 48 dp groß sowie als Bedienfläche nutzbar. Nicht änderbare Antworten haben keinen Pfeil und keine Klickwirkung. [Q1/A1, Q6/A2, ergänzende Q6/A6, ergänzende Q9/A9]
- „Teilnehmende“ wird als offener Listenabschnitt ohne zusätzliche Kartenbox, ohne Trennlinie zwischen jeder Person und nur mit einem ruhigen Abschnittsabstand gestaltet. [Ergänzende Q3/A3, ergänzende Q8/A8]
- Ein Reaktionssymbol, beispielsweise Smiley mit kleinem Plus, ersetzt das alleinstehende Plus. Der Termin erhält einen klar bezeichneten Abschnitt „Reaktionen“. Vorhandene Reaktionen und ihre Anzahlen bleiben sichtbar. [Q2/A1]
- Reihenfolge: Termindaten → Teilnehmende → Erinnerungen und Freigaben → Reaktionen → Kommentare. Klare Abstände und dezente Trennlinien schaffen die Gliederung. Die Nachrichteneingabe bleibt unten fixiert. [Q4/A2]
- Auch bei Kommentarreaktionen wird der neue Reaktionseinstieg verwendet, jedoch ohne zusätzliche Abschnittsüberschrift pro Kommentar. [Q5/A2]
- Auswahl, Zähler und Entfernen eigener Reaktionen sowie sämtliche bestehenden Funktionen und Berechtigungen bleiben erhalten. [Q3/A1, Q5/A2, Q6/A2]
- Lange Namen, schmale Displays, vergrößerte Schrift, helles/dunkles Design, mindestens 48 dp große Bedienflächen und verständliche Screenreader-Bezeichnungen gehören zur Abnahme. [Q6/A2]
- Die separate Terminstatuszeile unter dem Titel entfällt für bestätigte, vorläufige und abgesagte Termine. Abgesagte Termine bleiben durch einen Hinweis am Titel eindeutig erkennbar. Teilnahmestatus pro Person, zugrunde liegende Terminstatuswerte und Funktionen bleiben unverändert. [Q7/A3]

## Umfang und Ausschlüsse

Nur die Android-Terminansicht einschließlich ihrer Kommentarreaktionen. Keine Änderung der Weboberfläche, anderer Ansichten, Backend-/Datenverträge, Teilnahmeberechtigungen oder Reaktionslogik. Bestehende Regeln für eingeschränkte Sichtbarkeit bleiben erhalten. [Q3/A1, Q5/A2, Q6/A2]

Keine Umsetzung wurde beauftragt. Die Bestätigung dieses Konzepts ist weder Veröffentlichungs- noch Implementierungs- oder Abschlussfreigabe.

## Lokale Codebefunde

Stand: im Arbeitsverzeichnis untersucht; nicht als gegen den veröffentlichten Hauptbranch verifiziert auszugeben.

- `android/app/src/main/kotlin/com/timeleaf/ui/event/EventDetailScreen.kt`: `EventAttendees` zeigt bei schmalen Breiten den `AttendeeResponse`-Baustein als zweite Zeile innerhalb der Personenspalte. Der änderbare Status ist eine mindestens 48 dp hohe klickbare `Row` mit Dropdown, der nicht änderbare Status eine Textzeile mit anderer Innenformatierung. Der 32-dp-Initialenkreis, Abstände und die eigene Dropdown-Höhe erklären die sichtbaren Unterschiede plausibel.
- Dieselbe Datei: `ReactionsBar` verwendet `AddReactionChip` mit `Icons.Filled.Add`; dieser öffnet `ReactionPickerSheet`.
- `ReactionsBar` wird sowohl für den Termin als auch für Kommentare verwendet. Die gemeinsame Symboländerung ist ausdrücklich gewünscht; die Abschnittsüberschrift gehört nur zum Terminbereich.
- Dieselbe Datei: Der Titelbereich zeigt für vollständig sichtbare Termine über `event_detail_status` eine eigene Statuszeile für `CONFIRMED`, `TENTATIVE` oder `CANCELLED`. Diese Darstellung ist vom Teilnahmestatus in `EventAttendees` unabhängig.
- `android/app/src/test/kotlin/com/timeleaf/ui/design/DesignRenderingTest.kt`: Bestehende Termin-Darstellungstests decken 360/480 dp, hell/dunkel und Schriftfaktoren 1,0/1,3 ab. Außerdem existieren Tests für Statusinteraktion, Kommentarreaktionen und eingeschränkte Sichtbarkeit. Diese Datei hat bereits lokale Änderungen; diese sind zu erhalten.

## Begriffe: Lokaler Glossar-Snapshot

Quelle: `GLOSSARY.md`, zum Prüfzeitpunkt lokal und noch nicht versioniert. Kein veröffentlichter Repository-Link wurde verifiziert.

> **Event Participant (Beteiligte Person)**:
> A person assigned to an event, independently of whether their response is pending, accepted, or declined. Calendar membership alone does not make someone an event participant.
>
> **Optional Participant (Optionale beteiligte Person)**:
> An event participant whose participation is not required. Optionality is separate from the participant's response status.
>
> **Response Status (Teilnahmestatus)**:
> A participant's pending response, acceptance, or decline of an event. This does not determine whether their participation is optional or required.

Für dieses Issue bleibt „Teilnahmestatus“ die Antwort einer beteiligten Person, nicht der Status des gesamten Termins. Es werden keine neuen Fachbegriffe eingeführt. Ein ADR ist für diese leicht revidierbare Darstellungsänderung nicht erforderlich.

## Abwägungen und offene Punkte

- Einheitliche Personenzeilen ersetzen die optische Unterscheidung durch unterschiedliche Dropdown-Höhen; der Auswahlpfeil erhält die Erkennbarkeit der Änderbarkeit.
- Die kompakte Zeile trägt die Interaktionsfläche. Dadurch bleibt das 48-dp-Mindestmaß erhalten, ohne den Status als eigene hohe Unterzeile darzustellen.
- Das gemeinsame Reaktionssymbol sorgt für Konsistenz zwischen Termin und Kommentaren, ohne zusätzliche Überschriften an jedem Kommentar.
- Die genaue Material-Icon-Variante ist ein Implementierungsdetail; sie muss die bestätigte Bedeutung „Reaktion hinzufügen“ erkennbar transportieren.
- Bestätigte und vorläufige Termine benötigen keinen separaten Statushinweis mehr. Bei abgesagten Terminen bleibt die Information am Titel erhalten, damit die vereinfachte Darstellung nicht über eine Absage hinwegtäuscht. [Q7/A3]
- Es bleiben keine offenen Produktentscheidungen aus dem Interview. Die ursprüngliche Geräte-/App-Version und ein neuer Lauf zur visuellen Reproduktion sind nicht dokumentiert.

## Verifizierbare Abnahmekriterien

- [ ] Änderbare und nicht änderbare Teilnahmestatus stehen gleich ausgerichtet direkt unter dem Namen; Name und Status gehören visuell klar zur gleichen Person. [Q1/A1, ergänzende Q3/A3, ergänzende Q6/A6]
- [ ] Jede Personenzeile verwendet einen Initialenkreis von etwa 28 dp und bleibt kompakt; der Kreis ist keine dominierende Information. [Ergänzende Q3/A3, ergänzende Q7/A7]
- [ ] Die Zusammenfassung unter „Teilnehmende“ bleibt als eine kompakte, schwächere Zeile sichtbar; Einzelstatus bleiben vollständig lesbar. [Ergänzende Q4/A4]
- [ ] Nur änderbare Antworten besitzen einen kleinen Pfeil direkt beim Status und öffnen die bisherige Statusauswahl über eine mindestens 48 dp große Zeilenfläche. Nicht berechtigte Personen erhalten keine Klickwirkung oder neue Änderungsmöglichkeit. [Q1/A1, Q6/A2, ergänzende Q6/A6, ergänzende Q9/A9]
- [ ] Der Teilnehmendenbereich ist eine offene Liste ohne zusätzliche Kartenbox oder Trennlinie zwischen jeder Person und ist dezent vom nächsten Abschnitt getrennt. [Ergänzende Q8/A8]
- [ ] Der Termin-Reaktionsbereich trägt die Überschrift „Reaktionen“ und besitzt auch ohne vorhandene Reaktionen einen erkennbaren Reaktionseinstieg statt des alleinstehenden Plus. [Q2/A1]
- [ ] Die bestätigte Abschnittsreihenfolge ist umgesetzt; die Nachrichteneingabe bleibt unten fixiert. [Q4/A2]
- [ ] Kommentarreaktionen verwenden dasselbe neue Symbol ohne zusätzliche Überschrift pro Kommentar. [Q5/A2]
- [ ] Emoji-Auswahl, vorhandene Zähler und Entfernen eigener Reaktionen funktionieren unverändert. [Q2/A1, Q5/A2]
- [ ] Bei 360/480 dp Breite, hell/dunkel und Schriftfaktoren 1,0/1,3 überlappen oder beschneiden sich Texte und Bedienelemente nicht; lange Namen sind berücksichtigt. [Q6/A2; konkrete Testmatrix aus vorhandenen Tests]
- [ ] Geänderte Bedienflächen sind mindestens 48 dp groß und besitzen verständliche lokalisierte Screenreader-Bezeichnungen. [Q6/A2]
- [ ] Bestehende Funktionen, Berechtigungen und Schutzregeln bei eingeschränkter Sichtbarkeit bleiben erhalten. Web und andere Ansichten bleiben unverändert. [Q3/A1, Q6/A2]
- [ ] Die separate Terminstatuszeile unter dem Titel ist für alle drei Terminstatus entfernt. Abgesagte Termine bleiben am Titel ausdrücklich und nicht allein durch Farbe als abgesagt erkennbar; bestätigte und vorläufige Termine benötigen dort keinen Ersatzhinweis. Teilnahmestatus pro Person und zugrunde liegende Statuswerte/Funktionen bleiben unverändert. [Q7/A3]

## Prüfplan

Vor einer Umsetzung den aktuellen Code und die lokalen Änderungen erneut prüfen. Bestehende Tests in `DesignRenderingTest` gezielt erweitern, kein separates Screenshot-Framework einführen.

1. Statusinteraktion prüfen: änderbare Antwort öffnet Auswahl, nicht änderbare nicht; bestehende Statusoptionen bleiben erhalten.
2. Reaktionen am Termin und Kommentar prüfen: Einstieg, Auswahl, Zähler, Entfernen eigener Reaktion und unveränderte Anzeige der reagierenden Personen.
3. Bestehende Termin-Screenshotmatrix mit langen Namen und leeren/befüllten Reaktionen verwenden; Bilder visuell auf Ausrichtung, Gliederung und Überlappungen prüfen.
4. Semantik und Bedienflächen prüfen; bestehende Tests für eingeschränkte Sichtbarkeit beibehalten.
5. Fokussierte Tests und Kotlin-Kompilierung ausführen. Beispielsweise aus `android/`: `./gradlew :app:testDebugUnitTest --tests 'com.timeleaf.ui.design.DesignRenderingTest' --console=plain` und `./gradlew :app:compileDebugKotlin --console=plain`.
6. Soweit ein Gerät/Emulator verfügbar ist, fixe Nachrichteneingabe mit Tastatur sowie TalkBack prüfen. Nicht ausgeführte Geräteprüfungen ausdrücklich als unbestätigt berichten.
7. Bestätigte, vorläufige und abgesagte Termine rendern: keine separate Terminstatuszeile; bei Absage ein verständlicher Hinweis am Titel, auch mit langem Titel und vergrößerter Schrift. Unveränderte Teilnahmestatus und Schutzregeln bei eingeschränkter Sichtbarkeit prüfen.

Im Rahmen dieses Interviews wurden keine App-Tests ausgeführt und keine Implementierungsdateien geändert.

## Vollständiges verfügbares Interviewprotokoll

Die ursprünglichen drei sichtbaren Fragerunden sowie die spätere Ergänzungsrunde und alle Nutzerantworten sind unten wortgetreu wiedergegeben. Beide Originalnotizen stehen oben. Dazwischen erfolgte technische Fortschrittsmeldungen sind keine zusätzlichen Interviewfragen oder Entscheidungen. Die Screenshots sind nicht eingebettet; ihre eingeschränkte Verfügbarkeit ist oben ausdrücklich dokumentiert.

<details>
<summary>Interview: ursprüngliche Q1–Q7 und ergänzende Q1–Q9</summary>

### Assistent: Runde 1

Im Code ist „Zugesagt“ bei selbst verwaltbaren Personen ein Textbutton, bei anderen normaler Text. Das erklärt den unterschiedlichen Einzug und Abstand im Screenshot. Das einzelne Plus öffnet tatsächlich die Reaktionsauswahl.

**Q1 – Teilnahmestatus:** Meinst du mit „deplatziert“ das grüne „Zugesagt“ unter Lennart? Soll der Status bei allen Personen einheitlich direkt unter dem Namen stehen und bei änderbaren Antworten einen kleinen Pfeil erhalten?

Meine Empfehlung: ja. Gleiche Ausrichtung und Schriftgröße; der Pfeil kennzeichnet die Auswahlmöglichkeit.

**Q2 – Reaktionen:** Soll das alleinstehende Plus durch ein erkennbares Reaktionssymbol, etwa einen Smiley mit kleinem Plus, in einem klar bezeichneten Abschnitt „Reaktionen“ ersetzt werden?

Meine Empfehlung: ja. Bestehende Reaktionen bleiben dort mit Anzahl sichtbar; Antippen des Symbols öffnet weiterhin die Emoji-Auswahl.

**Q3 – Umfang:** Sollen wir zunächst nur die Android-Terminansicht übersichtlicher gestalten, einschließlich der Bereiche für Teilnehmende, Erinnerungen, Freigaben, Reaktionen und Kommentare, ohne Funktionen oder Berechtigungen zu ändern?

Meine Empfehlung: ja. Web und andere Ansichten bleiben zunächst außerhalb des Issues.

Du kannst mit „1–3 ja“ antworten oder einzelne Punkte korrigieren. Es wurde noch nichts geändert.

### Nutzer: A1 zu Q1–Q3

ja zu allem

### Assistent: Runde 2

Damit sind die einheitliche Statusdarstellung, der erkennbare Reaktionseinstieg und der Umfang „nur Android-Terminansicht“ bestätigt.

**Q4 – Gliederung:** Soll die Reihenfolge künftig so aussehen: Termindaten → Teilnehmende → Erinnerungen und Freigaben → Reaktionen → Kommentare? Die Nachrichteneingabe bleibt unten fixiert.

Meine Empfehlung: ja, mit klaren Abständen und dezenten Trennlinien.

**Q5 – Kommentarreaktionen:** Termin und Kommentare verwenden aktuell denselben Reaktionsbaustein. Soll auch bei Kommentaren das Plus durch das neue Reaktionssymbol ersetzt werden, ohne dort eine zusätzliche Überschrift einzufügen?

Meine Empfehlung: ja, damit dieselbe Aktion überall gleich erkennbar ist. Auswahl, Zähler und Entfernen eigener Reaktionen bleiben unverändert.

**Q6 – Abnahmekriterien:** Sollen wir zusätzlich festhalten: kein Überlappen oder Abschneiden bei schmalen Displays, langen Namen und vergrößerter Schrift; Prüfung in hellem und dunklem Design; mindestens 48 dp große Bedienflächen und verständliche Screenreader-Bezeichnungen?

Meine Empfehlung: ja. Nicht änderbare Teilnahmestatus erhalten keinen Auswahlpfeil; vorhandene Berechtigungen bleiben unverändert.

### Nutzer: A2 zu Q4–Q6

ja zu allem

### Assistent: Zwischenstand und Veröffentlichungsfrage, noch nicht freigegeben

Der vollständige [Issue-Entwurf mit Interviewprotokoll](docs/issues/android-event-detail-clarity-draft.md) ist bereit.

Ziel ist das **private Repository Pr3st0n007/TimeLeaf**. Der Entwurf enthält den Vornamen „Lennart“ im wörtlichen Interview; die Screenshots werden nicht angehängt. Zusätzliche Issue-Kommentare sind nicht geplant.

Darf ich diesen Entwurf unverändert dort veröffentlichen, oder soll der Vorname vorher anonymisiert werden? Eine Umsetzung erfolgt noch nicht.

### Nutzer: Ergänzung mit weiterem Screenshot

der terminstatus wird auch nicht benötigt:

### Assistent: Runde 3

Verstanden: Auch die Zeile **„Terminstatus: Bestätigt“ unter dem Titel** soll entfallen.

**Q7 – Alle Terminstatus:** Soll diese Zeile grundsätzlich verschwinden, also auch bei vorläufigen und abgesagten Terminen? Der Teilnahmestatus pro Person („Zugesagt“ usw.) bleibt davon unabhängig erhalten.

Meine Empfehlung: Die separate Zeile entfällt überall; **abgesagte Termine bleiben aber eindeutig als abgesagt erkennbar**, etwa durch einen entsprechenden Hinweis am Titel. Die zugrunde liegenden Statuswerte und Funktionen bleiben unverändert.

Soll ich das so in den Entwurf aufnehmen? Veröffentlicht ist noch nichts.

### Nutzer: A3 zu Q7

deine empfehlung

### Ergänzende Runde 1 — Assistent

❓ **Q1 – Gemeinte Oberfläche:** Meinst du mit „teilnehmende menü“ den gezeigten Abschnitt „Teilnehmende“ auf der Terminansicht, nicht den separaten Verwaltungsdialog „Teilnahme und Freigaben“?

➡️ Empfehlung: ja; aktuell und technisch passt die Notiz zur Terminansicht.

❓ **Q2 – Verhältnis zum bestehenden Entwurf:** Soll dieser neue Satz als Fortsetzung/Ergänzung derselben Anforderung verstanden werden, statt als separates Issue?

➡️ Empfehlung: ja, weil beide Notizen dasselbe UI-Problem im Bereich „Teilnehmende“ ansprechen; Umfangsänderungen werden trotzdem ausdrücklich bestätigt, nicht automatisch übernommen.

### Nutzer: A1 zu ergänzender Q1–Q2

- Gemeinte Oberfläche: Ja, Abschnitt „Teilnehmende“ in der Terminansicht
- Verhältnis zum bestehenden Entwurf: Ja, als Fortsetzung/Ergänzung des bestehenden Entwurfs

### Ergänzende Runde 2 — Assistent

❓ **Q3 – Was ist am gezeigten Bereich noch hässlich?** Welche der folgenden Kritikpunkte entsprechen deinem „sieht doof aus“? Bitte alles markieren und konkret ergänzen, was fehlt.

➡️ Empfehlung: Die Hauptursachen sind der unterschiedliche Eindruck zwischen „Antwort ausstehend“ und „Zugesagt“ sowie der große Abstand/unklare Zusammenhang zwischen Person und Status; den aktuellen Funktionsumfang belassen und nur diese Darstellung vereinheitlichen.

❓ **Q4 – Zusammenfassung über den Personen:** Soll die Zeile „1 Zugesagt · 1 Antwort ausstehend“ bleiben? Sie ergänzt die Einzelzeilen um einen schnellen Überblick, ist aber bei wenigen Personen möglicherweise redundant.

➡️ Empfehlung: ja, als kompakte Zusammenfassung beibehalten, aber visuell deutlich schwächer und weniger hoch als die Personenliste gestalten.

❓ **Q5 – Geltungsbereich des bestehenden Entwurfs:** Übernimmt der Fortsetzungsentwurf weiterhin die bereits bestätigten benachbarten Änderungen (Reaktionseinstieg, klare Abschnittsreihenfolge, Entfernen der separaten Terminstatuszeile), obwohl deine neue Notiz speziell die Teilnehmenden betrifft?

➡️ Empfehlung: ja, alle früheren Entscheidungen bleiben als bestätigter Gesamtumfang im selben Issue; keine neuen Funktionen oder Backend-Änderungen.

### Nutzer: A2 zu ergänzender Q3–Q5

- Visuelle Kritikpunkte: Änderbarer und nicht änderbarer Status wirken unterschiedlich dargestellt; Großer Leerraum/zu hohe Personenzeilen; Name und Status gehören visuell nicht eindeutig zusammen; Avatare sind zu groß oder zu dominant; Die Zusammenfassung wirkt wie eine eigene, unklare Zeile; Der Bereich insgesamt wirkt wie eine unruhige Karte/Box; Der Pfeil oder die Auswahlmöglichkeit ist unklar.
- Ergänzung in eigenen Worten: leer.
- Zusammenfassung behalten: Ja, kompakte Zusammenfassung beibehalten.
- Frühere Entscheidungen übernehmen: Ja, Reaktionen/Reihenfolge/Terminstatus bleiben Teil des selben Issues.

### Ergänzende Runde 3 — Assistent

❓ **Q6 – Aufbau jeder Personenzeile:** Soll die Zeile künftig so aufgebaut sein: kleiner Kreis links, daneben Name oben und Teilnahmestatus direkt darunter, bei änderbaren Antworten ein kleiner Pfeil rechts; die ganze Zeile bleibt die mindestens 48-dp große Bedienfläche? „Optional“ bleibt als separate, schwächere Information erhalten.

➡️ Empfehlung: ja. Das beseitigt die eigene hohe Dropdown-Zeile, hält Name und Status eindeutig zusammen und vermeidet einen Status-Textblock neben statt unter dem Namen.

❓ **Q7 – Avatargröße:** Soll der Initialen-Kreis von derzeit 32 dp auf etwa 28 dp verkleinert werden, damit er nicht dominiert, während die Personenzeile weiterhin schnell erkennbar bleibt?

➡️ Empfehlung: ja; 28 dp ist visuell ruhig, der Name bleibt die Hauptinformation und die Bedienfläche wird unabhängig davon groß genug gehalten.

❓ **Q8 – Abschnittsumrandung und Abstände:** Soll „Teilnehmende“ als offener, einfacher Listenabschnitt erscheinen — ohne zusätzliche Kartenbox, mit nur ruhigem Abstand zur Zusammenfassung und einer dezenten Trennung zum nächsten Abschnitt?

➡️ Empfehlung: ja. Keine neue Karte, keine zusätzliche Rahmenfläche und keine horizontale Linie zwischen jeder Person; nur der Abschnitt wird vom Rest der Termindetails getrennt.

❓ **Q9 – Auswahlhinweis:** Soll der Pfeil bei änderbaren Antworten klein und direkt beim Status stehen, während nicht änderbare Antworten keinerlei Pfeil und keinerlei Klickwirkung zeigen?

➡️ Empfehlung: ja. Der Pfeil erklärt die Interaktion, ohne den Status optisch wie einen großen Button oder ein separates Menü wirken zu lassen.

### Nutzer: A3 zu ergänzender Q6–Q9

- Personenzeile: Ja, kompakte Zeile wie empfohlen.
- Abweichender Aufbau: leer.
- Avatargröße: Ja, etwa 28 dp.
- Andere Avatargröße: leer.
- Abschnittsumrandung: Ja, offener Listenabschnitt wie empfohlen.
- Auswahlhinweis: Ja, kleiner Pfeil direkt beim Status nur bei änderbaren Antworten.
- Anderer Hinweis: leer.

</details>
