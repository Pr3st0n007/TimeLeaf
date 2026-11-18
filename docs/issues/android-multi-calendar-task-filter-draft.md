# Android: Mehrere Kalender im Aufgabenfilter auswählen

## Originalnotiz

> ich möchte bei den aufhgaben auch mehrere kalender auswählen können (aktuell nur single oder alle)

Der beigefügte Screenshot zeigt das Kalenderfilter-Menü auf dem Android-Aufgabenbildschirm mit „Alle Kalender“ und einzelnen Kalendern. Der Screenshot wird nicht in den Issue-Entwurf übernommen: Er enthält Kalendernamen, die persönliche Informationen offenbaren könnten. Es wurden keine dieser Namen in den Entwurf kopiert.

## Problem und Ziel

Der Kalenderfilter der Android-Aufgabenliste kann derzeit entweder alle Kalender oder genau einen Kalender berücksichtigen. Gewünscht ist, mehrere ausgewählte Kalender gemeinsam zu filtern, ohne die Zuordnung einer Aufgabe zu ändern: Jede Aufgabe bleibt genau einem Kalender zugeordnet.

## Bestätigtes Konzept und Umfang

- Mehrere Kalender lassen sich im Kalenderfilter der Android-Aufgabenliste auswählen. Die Auswahl ist ein Aufgabenlistenfilter, keine Mehrfachzuordnung von Aufgaben. (Q1, A1)
- Die Auswahl funktioniert sowohl im Kalender-Chip-Menü als auch im erweiterten Filterdialog. Das Chip-Menü wendet Änderungen sofort an und bleibt beim Umschalten geöffnet; der Dialog behält seine bestehende Schaltfläche „Anwenden“. (Q6–Q7, A2)
- Von „Alle Kalender“ aus wird die erste einzeln ausgewählte Option zur einzigen Auswahl. Weitere Kalender lassen sich hinzufügen oder entfernen. „Alle Kalender“ setzt die explizite Auswahl zurück; wird der letzte ausgewählte Kalender entfernt, gilt wieder „Alle Kalender“. (Q3, Q7, A1–A2)
- Aufgaben aus jedem ausgewählten Kalender werden einbezogen (ODER zwischen ausgewählten Kalendern). Status-, Fälligkeits-, Prioritäts- und Suchfilter bleiben zusätzlich wirksam (UND mit dem Kalenderfilter). (Q4, A1)
- Bei genau einem ausgewählten Kalender zeigt der Chip dessen Namen, bei mehreren eine lokalisierte Anzahl, sonst „Alle Kalender“. (Q8, A2)
- „Alle Kalender“ schließt auch künftig hinzukommende Kalender ein. Eine explizite Auswahl aller derzeit vorhandenen Kalender bleibt eine konkrete Auswahl und erweitert sich nicht automatisch. (Q9, A3)
- Die Auswahl hat dieselbe Lebensdauer wie die bestehenden Android-Aufgabenfilter und wird nicht dauerhaft über App-Neustarts gespeichert. „Filter löschen“ stellt „Alle Kalender“ wieder her. (Q5, A1)

Nicht im Umfang: Web-Aufgabenfilter, Kalenderauswahl beim Erstellen oder Bearbeiten einer Aufgabe, Widgets, Datenmodell oder API. Die Kalenderauswahl beeinflusst ausschließlich die angezeigten Aufgaben.

## Relevante Codebefunde

Die folgenden Pfade beschreiben den lokalen Workspace-Stand bei der Vorbereitung; sie sind keine unabhängig geprüften Remote-Links. Das Repository ist privat.

- [`TaskListViewModel.kt`](../../android/app/src/main/kotlin/com/timeleaf/ui/tasks/TaskListViewModel.kt#L92) speichert derzeit `calendarFilter` als einzelne optionale Kalender-ID. Ein `null`-Wert bedeutet alle Kalender; die sichtbaren Aufgaben werden lokal anhand dieser einen ID gefiltert. `clearFilters()` setzt den Filter auf den Standard zurück.
- [`TaskListScreen.kt`](../../android/app/src/main/kotlin/com/timeleaf/ui/tasks/TaskListScreen.kt#L385) fasst den aktuellen Filter im Kalender-Chip zusammen. Das Chip-Menü schließt sich derzeit nach einer einzelnen Kalenderauswahl; der erweiterte Filterdialog verwendet ebenfalls eine einzelne ID und übernimmt Änderungen erst beim Anwenden.
- [`TaskListViewModelTest.kt`](../../android/app/src/test/kotlin/com/timeleaf/ui/tasks/TaskListViewModelTest.kt#L305) deckt bereits die Kombination aus Prioritäts- und Einzelkalenderfilter sowie das Zurücksetzen ab.
- [`TaskFilterUiTest.kt`](../../android/app/src/test/kotlin/com/timeleaf/ui/tasks/TaskFilterUiTest.kt#L92) prüft den bestehenden Einzelkalenderpfad und das Löschen der Filter.
- Die Web-Komponente [`TaskFilters.tsx`](../../apps/web/src/components/tasks/TaskFilters.tsx) unterstützt ebenfalls nur „Alle Kalender“ oder einen Kalender. Sie bleibt für diesen Vorschlag unverändert.
- Die Android-Stringdateien enthalten bereits lokalisierte Kalenderfilter-Texte für Englisch, Deutsch und Spanisch. Neue Texte für die Mehrfachauswahl müssen in allen drei Sprachdateien ergänzt werden.

## Technischer Ansatz und Abwägungen

Der Filterzustand soll eine explizite Menge von Kalender-IDs abbilden; die leere Auswahl repräsentiert den separaten Zustand „Alle Kalender“. Die Aufgaben können weiterhin lokal mit der ausgewählten Menge gefiltert werden. Der bestehende Netzwerkvertrag und die Kalenderzuordnung einer Aufgabe müssen dafür nicht geändert werden.

Eine unveränderte Einzel-/Alle-Auswahl wäre minimal, erfüllte aber das gewünschte Filtern über eine selbst gewählte Teilmenge nicht. Den Namen aller ausgewählten Kalender im Chip auszuschreiben, wäre bei vielen Kalendern unhandlich; deshalb zeigt der Chip bei mehreren Kalendern die lokalisierte Anzahl, während die Menüoptionen die Auswahl sichtbar machen.

## Annahmen und offene Fragen

- Keine offenen fachlichen Fragen nach A3. Der Nutzer hat das gemeinsame Verständnis anschließend ausdrücklich bestätigt.
- Die sichtbaren Kalenderoptionen folgen weiterhin der vorhandenen Android-Kalenderliste; es werden keine neuen Berechtigungen oder Kalenderdaten eingeführt.
- Die genaue technische Darstellung der Auswahlindikatoren soll in der Implementierungsprüfung an den bestehenden Compose-Komponenten ausgerichtet werden.

## Glossar-Snapshot

Quelle: [`GLOSSARY.md`](../../GLOSSARY.md), lokaler und nicht vollständig committeter Workspace-Stand. Es wird kein veröffentlichter Remote-Link behauptet.

> **Task Calendar Filter (Aufgaben-Kalenderfilter)**:
> A task-list filter that includes tasks belonging to one or more selected calendars. “All calendars” includes calendars added later; selecting every currently available calendar remains an explicit selection.

## ADR-Snapshot

Kein einschlägiger ADR gefunden. Der vorhandene [`0001-offline-mutation-conflicts.md`](../adr/0001-offline-mutation-conflicts.md) behandelt Offline-Mutationskonflikte und ist für diesen Filter nicht relevant; eine ADR ist für diese umkehrbare UI- und Filtererweiterung nicht erforderlich.

## Akzeptanzkriterien

- [ ] Im Android-Aufgabenfilter können mehrere Kalender gleichzeitig ausgewählt werden; eine Aufgabe bleibt genau einem Kalender zugeordnet. (Q1, A1)
- [ ] Sowohl das Kalender-Chip-Menü als auch der erweiterte Filterdialog unterstützen dieselbe Mehrfachauswahl. Das Chip-Menü wendet unmittelbar an und bleibt beim An-/Abwählen geöffnet; der Dialog übernimmt Änderungen erst mit „Anwenden“. (Q6–Q7, A2)
- [ ] Von „Alle Kalender“ aus setzt die erste Einzelwahl den Filter auf genau diesen Kalender; weitere Einträge lassen sich hinzufügen und entfernen. „Alle Kalender“ ist exklusiv und stellt den ungefilterten Kalenderzustand her. Wird die letzte explizite Auswahl entfernt, gilt ebenfalls „Alle Kalender“. (Q3, Q7, A1–A2)
- [ ] Aufgaben aus einem der ausgewählten Kalender werden angezeigt; alle übrigen Aufgabenfilter wirken zusätzlich. (Q4, A1)
- [ ] Der Chip zeigt den Namen eines einzelnen ausgewählten Kalenders, bei mehreren eine lokalisierte Anzahl und ohne explizite Auswahl „Alle Kalender“. (Q8, A2)
- [ ] „Alle Kalender“ umfasst auch später hinzugefügte Kalender; eine explizite Auswahl aller vorhandenen Kalender umfasst neue Kalender nicht automatisch. (Q9, A3)
- [ ] „Filter löschen“ stellt „Alle Kalender“ wieder her; die Mehrfachauswahl wird nicht dauerhaft über App-Neustarts gespeichert. (Q5, A1)
- [ ] Web, Aufgaben-Widgets, Aufgaben-Editor und Aufgaben-Kalenderzuordnung bleiben unverändert.
- [ ] Alle neuen UI-Texte sind in Englisch, Deutsch und Spanisch vorhanden.

## Verifikationsplan

- ViewModel-Tests für null, einen, mehrere und alle derzeit sichtbaren Kalender; prüfen, dass Aufgaben aus ausgewählten Kalendern eingeschlossen und andere ausgeschlossen werden.
- Kombinierte Filtertests für Kalenderauswahl zusammen mit Status, Priorität und Fälligkeit sowie für „Filter löschen“.
- UI-Tests für Mehrfachauswahl, Hinzufügen/Entfernen im geöffnet bleibenden Chip-Menü, Chip-Zusammenfassung und den Anwenden-/Abbrechen-Fluss des erweiterten Dialogs.
- Prüfen, dass eine explizite Auswahl nicht automatisch um einen später hinzugefügten Kalender erweitert wird und „Alle Kalender“ dies tut.
- Android-String-Key-Parität für Englisch, Deutsch und Spanisch prüfen; anschließend die fokussierten Android-Tests und den Android-Lintlauf ausführen.

## Veröffentlichung und Datenschutz

Geplantes Ziel: `Pr3st0n007/TimeLeaf` (privat; über GitHub am 19.11.2026 geprüft). Der Screenshot zeigt Kalendernamen. Er ist nicht Teil dieses Entwurfs und soll nicht hochgeladen werden; die sichtbaren Namen wurden nicht übernommen. Es wurden keine weiteren Inhalte redigiert. Bitte prüfe vor Veröffentlichung, ob die Screenshot-Beschreibung und der hier wiedergegebene vollständige Interviewtext so in das private Repository übernommen werden dürfen. Veröffentlichung erfolgt nur nach ausdrücklicher Freigabe dieses Entwurfs und des Zielrepositories; sie ist keine Implementierungsfreigabe. Geplante Issue-Kommentare: keine.

## Interview

Das folgende `<details>`-Transkript enthält die vollständigen verfügbaren fachlichen Fragen und Antworten in Reihenfolge. Die Originalnotiz steht oben wörtlich. Es wurden keine fehlenden Gesprächsteile ergänzt oder als vollständig behauptet, die nicht verfügbar waren.

<details>
<summary>Vollständiges verfügbares Interview: Q1–Q9 und Bestätigung</summary>

### GitHub Copilot: Fragenrunde 1

Ich habe mir den Screenshot und die bestehende Aufgabenfilterung angesehen. Im Android-Code und im Web-Aufgabenfilter gibt es jeweils derzeit „Alle Kalender“ oder genau einen Kalender. Aufgaben selbst gehören weiterhin zu genau einem Kalender; die Kalenderauswahl hier ist ein Filter für die Aufgabenliste.

Bitte beantworte diese erste Fragerunde. „Ja“ bei Q1–Q5 nimmt jeweils die Empfehlung an; du kannst einzelne Antworten ändern oder ergänzen.

**Q1 – Was soll mehrfach auswählbar sein?**  
Empfehlung: Ja – mehrere Kalender im Kalenderfilter der Aufgabenliste auswählen. Eine Aufgabe bleibt weiterhin genau einem Kalender zugeordnet; keine Mehrfach-Kalenderzuordnung pro Aufgabe.

**Nutzer:** q1_meaning=ja

**Q2 – Plattformumfang**  
Empfehlung: Nur Android, passend zum Screenshot. Der Web-Aufgabenfilter erlaubt aktuell ebenfalls nur „Alle“ oder einen Kalender. Wähle Android und Web, wenn auch dort mehrere Kalender filterbar sein sollen.

**Nutzer:** q2_scope=Nur Android-Aufgabenliste

**Q3 – Auswahlverhalten**  
Empfehlung: Einzelne Kalender lassen sich unabhängig an- und abwählen; „Alle Kalender“ ist exklusiv und setzt die Einzelauswahl zurück. Wenn der letzte einzeln gewählte Kalender abgewählt wird, gilt wieder „Alle Kalender“.

**Nutzer:** q3_selection=Empfehlung übernehmen

**Q4 – Zusammenspiel mit anderen Filtern**  
Empfehlung: Aufgaben aus einem der ausgewählten Kalender einschließen (ODER zwischen Kalendern); Status-, Fälligkeits-, Prioritäts- und Suchfilter bleiben zusätzlich wirksam (UND mit dem Kalenderfilter).

**Nutzer:** q4_combination=deine Empfehlung

**Q5 – Wie lange die Auswahl merken?**  
Empfehlung: Wie die bestehenden Android-Aufgabenfilter im laufenden Aufgabenlisten-Zustand halten; „Filter löschen“ stellt „Alle Kalender“ wieder her. Nicht dauerhaft über App-Neustarts speichern.

**Nutzer:** q5_persistence=Wie bestehende Filter; nicht dauerhaft speichern

### GitHub Copilot: Fragenrunde 2

Danke. Damit sind Aufgaben-Kalenderfilter auf Android gemeint, nicht die Zuordnung einer Aufgabe; Web bleibt unverändert. Im Android-Code gibt es für denselben Kalenderfilter zwei Einstiege: den Kalender-Chip mit Menü und zusätzlich den erweiterten Filterdialog. Der erste wirkt direkt, der Dialog übernimmt Änderungen erst mit „Anwenden“.

Hier ist die nächste Fragerunde zu den noch offenen UI-Entscheidungen. „Ja“ bei Q6–Q8 übernimmt jeweils die Empfehlung.

**Q6 – Beide Android-Einstiege**  
Soll Mehrfachauswahl sowohl im Kalender-Chip-Menü als auch im erweiterten Filterdialog funktionieren? Empfehlung: Ja, beide ändern denselben Kalenderfilter; das bestehende Sofort-Anwenden im Menü und „Anwenden“ im Dialog bleiben erhalten.

**Nutzer:** q6_surfaces=deine Empfehlung

**Q7 – Verhalten beim Auswählen**  
Empfehlung: Wenn aktuell „Alle Kalender“ gilt und ein einzelner Kalender angehakt wird, ist zunächst nur dieser Kalender ausgewählt. Weitere Kalender werden hinzugefügt; erneutes Antippen entfernt sie. „Alle Kalender“ setzt die Auswahl zurück und ist exklusiv. Im Chip-Menü bleibt das Menü beim An-/Abwählen geöffnet; außerhalb tippen oder Zurück schließt es.

**Nutzer:** q7_interaction=deine Empfehlung

**Q8 – Anzeige der Mehrfachauswahl**  
Empfehlung: Der Kalender-Chip zeigt bei genau einem ausgewählten Kalender dessen Namen, bei mehreren eine lokalisierte Anzahl (z. B. „2 Kalender“) und bei keiner Auswahl „Alle Kalender“.

**Nutzer:** q8_summary=Empfehlung übernehmen

### GitHub Copilot: Fragenrunde 3

Eine letzte fachliche Kante ist noch offen: „Alle Kalender“ kann alle aktuell und künftig verfügbaren Kalender bedeuten, während eine Mehrfachauswahl eine konkrete Liste von Kalendern meint. Soll eine manuelle Auswahl aller derzeit sichtbaren Kalender weiterhin eine konkrete Auswahl bleiben?

**Q9 – Alle einzeln angehakt**  
Empfehlung: Ja. „Alle Kalender“ bleibt ein eigener Filterzustand, der auch später hinzukommende Kalender einschließt. Werden alle derzeit vorhandenen Kalender einzeln markiert, bleibt das eine konkrete Auswahl dieser Kalender; neu hinzukommende Kalender sind erst nach Auswahl eingeschlossen.

**Nutzer:** Empfehlung übernehmen

### Gemeinsames Verständnis

Hier ist das gemeinsame Verständnis, das ich in den Issue-Entwurf übernehmen würde:

- **Originalnotiz:** „ich möchte bei den aufhgaben auch mehrere kalender auswählen können (aktuell nur single oder alle)“; der Screenshot zeigt den Android-Aufgabenbildschirm.
- **Ziel:** Im Android-Aufgabenlistenfilter mehrere Kalender auswählen können. Aufgaben selbst bleiben jeweils genau einem Kalender zugeordnet. Web-Aufgabenfilter, Aufgabenerstellung/-bearbeitung und Widgets bleiben unverändert.
- **Oberflächen:** Die Mehrfachauswahl steht sowohl im Kalender-Chip-Menü als auch im erweiterten Filterdialog zur Verfügung. Das Menü wendet sofort an und bleibt beim Umschalten geöffnet; der Dialog behält sein „Anwenden“ bei.
- **Auswahl:** Von „Alle Kalender“ aus macht die erste Einzelauswahl diesen einen Kalender zum Filter; weitere Kalender lassen sich hinzufügen/entfernen. „Alle Kalender“ ist exklusiv und setzt die Einzelauswahl zurück. Wird der letzte einzeln gewählte Kalender abgewählt, gilt wieder „Alle Kalender“.
- **Filterlogik:** Aufgaben aus irgendeinem ausgewählten Kalender (ODER) werden angezeigt; Status-, Fälligkeits-, Prioritäts- und Suchfilter wirken zusätzlich (UND). Bei einem Kalender zeigt der Chip dessen Namen, bei mehreren die Anzahl, sonst „Alle Kalender“.
- **Lebensdauer:** Wie die bestehenden Android-Filter; nicht dauerhaft über App-Neustarts. „Filter löschen“ stellt „Alle Kalender“ wieder her.
- **Sonderfall:** Eine explizite Auswahl aller derzeit vorhandenen Kalender bleibt eine konkrete Liste. Nur „Alle Kalender“ schließt auch später hinzugefügte Kalender automatisch ein.

Die Codeprüfung bestätigt, dass Android aktuell null oder eine Kalender-ID filtert; das Web hat ebenfalls nur Einzel-/Alle-Auswahl, wird hier aber ausdrücklich nicht geändert. Ich habe den geklärten Begriff „Aufgaben-Kalenderfilter“ in [GLOSSARY.md](../../GLOSSARY.md) ergänzt. Die bisherigen, bereits vorhandenen Arbeitsänderungen in diesem Repository bleiben unangetastet.

Bestätigst du, dass dies unser gemeinsames Verständnis ist?

**Nutzer:** Ja

</details>
