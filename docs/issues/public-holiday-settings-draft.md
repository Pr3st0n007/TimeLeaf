# Feiertags- und Bundeslandkonfiguration in die Einstellungen verlagern

## Veröffentlichungsfreigabe und Datenschutz

**Entwurf. Keine Veröffentlichungs-, Implementierungs- oder Abschlussfreigabe.**

Vorgesehenes Zielrepository: `Pr3st0n007/TimeLeaf` (`PRIVATE`).

Der bereitgestellte Screenshot zeigt den Android-Kalender einschließlich
Personen- und Kalendernamen sowie die aktuelle Filterleiste. Er wird in diesem
Entwurf nur beschrieben und nicht als Issue-Anhang eingeplant. Der Screenshot
darf nur nach ausdrücklicher Freigabe und gegebenenfalls mit redigierten Namen
veröffentlicht werden.

## Originalnotiz

> Feiertage und bundeslandauswahl zurück in die einstellungen. Werden konfiguriert und dann angezeigt. Keine filter möglichkeit, da sehr groß und platz wegnehmend. konfigoruation soll in die settings

Der bereitgestellte Android-Screenshot zeigt `Feiertage` und den ausgewählten
Bundeslandstatus in derselben expandierten Filterleiste wie Personen, Kalender
und Aufgaben. Die Leiste nimmt einen erheblichen Teil über dem Monatskalender
ein.

## Problem und Ziel

Die Feiertagskonfiguration befindet sich heute an unterschiedlichen Stellen:
Web bietet Sichtbarkeit und eine einfache Bundeslandauswahl im Profil, Android
zeigt im Profil nur den Sichtbarkeitsschalter und verschiebt die Mehrfachauswahl
der Bundesländer in die Kalenderfilterleiste. Android-Widgets konfigurieren
Feiertage erneut unabhängig vom Profil.

Ziel ist eine einzige, kontoweite Konfiguration in den Einstellungen für Web
und Android. Die Auswahl wird nach dem Speichern in Kalendern und Widgets
verwendet; im Kalender selbst gibt es keine Feiertags-Filtersteuerung mehr.

## Bestätigtes Konzept

- **Plattformumfang:** Web und Android. [Q1/A1, Q16/A16]
- **Ort:** Profil/Einstellungen mit eigenem Abschnitt für Feiertage. [Q5/A5]
- **Steuerung:** Ein Sichtbarkeitsschalter und eine Mehrfachauswahl deutscher
  Bundesländer. [Die späte Ergänzung zu A12 korrigiert Q3/A3 ausdrücklich;
  Q13/A13, Q16/A16]
- **Leere Auswahl:** Nur bundesweite Feiertage; keine Auswahl bedeutet nicht
  „alle Bundesländer“. [Q13/A13]
- **Vereinigungsmenge:** Es werden Feiertage aus allen gewählten Bundesländern
  angezeigt. Gilt derselbe Feiertag in mehreren gewählten Bundesländern, wird
  er nur einmal am Datum dargestellt. [Q14/A14]
- **Kalenderfilter:** Android entfernt Feiertags-Sichtbarkeit und
  Bundeslandauswahl vollständig aus der Kalenderfilterleiste. [Q2/A2]
- **Widgets:** Monats- und Agenda-Widgets erhalten die Feiertagskonfiguration
  nur aus dem Profil; eigene Widget-Auswahlfelder entfallen. [Q4/A4]
- **Speichern:** Änderungen werden bei erfolgreichem Speichern des Profils
  wirksam und anschließend von Kalendern und Widgets übernommen. [Q6/A6,
  Q12/A12]
- **Kanonische Quelle:** Aktivierung und Bundeslandmenge werden als
  Konto-Profilwerte serverseitig gespeichert und zwischen Web und Android
  synchronisiert. [Q9/A9]
- **Standard:** Anzeige ist aktiviert und ohne gewählte Bundesländer werden nur
  bundesweite Feiertage angezeigt. [Q10/A10]
- **Deaktivierung:** Die Bundeslandmenge bleibt gespeichert. Die Auswahl ist bei
  ausgeschalteter Anzeige im Einstellungsformular deaktiviert und wird beim
  erneuten Einschalten wiederverwendet. [Q11/A11]
- **Migration:** Eine vorhandene lokale Android-Mehrfachauswahl wird in die
  neue Konto-Einstellung übernommen. Falls lokal keine Auswahl existiert, ist
  die bisherige Profil-Einzelwahl der Startwert. Der alte lokale
  Kalender-Sichtbarkeitsschalter wird nicht mehr verwendet. [Q15/A15]
- **Betroffene Ansichten:** Monats-, Wochen- und Tagesansicht sowie Monats- und
  Agenda-Widgets. [Q8/A8]

## Umfang und Ausschlüsse

Im Umfang:

- Konto-API und Datenmodell für eine Menge deutscher Bundesländer.
- Kompatible Migration der bisherigen Einzel-Bundeslandauswahl.
- Profiloberflächen in Web und Android für Sichtbarkeit und Mehrfachauswahl.
- Entfernung der Feiertagskonfiguration aus der Android-Kalenderfilterleiste.
- Umstellung der Android-Widgetkonfiguration auf die globale Auswahl.
- Konsistente Feiertagsvereinigung und Deduplizierung in allen betroffenen
  Darstellungen.
- Synchronisierung nach erfolgreichem Profil-Speichern.

Außerhalb des Umfangs:

- Andere Feiertagsländer oder Ferienkalender.
- Kommunal- oder gemeindeabhängige Feiertage; die bestehenden deutschen Regeln
  bleiben maßgeblich.
- Neues Filtermodell für Personen, Kalender oder Aufgaben.
- Bearbeitung des Feiertagskalenders oder Verwaltung als gemeinsamer Kalender.
- Änderungen am rechtlichen Datensatz, sofern nicht für die technische
  Mehrfachauswahl zwingend erforderlich.

Diese Bestätigung und eine spätere Issue-Veröffentlichung sind weder
Implementierungs- noch Abschlussfreigabe.

## Lokale Codebefunde

Stand: lokaler Arbeitsstand untersucht; nicht als gegen den veröffentlichten
Hauptbranch verifiziert auszugeben. Es wurden bei dieser Untersuchung keine
vorhandenen Arbeitsbereichsänderungen festgestellt.

- `CalendarScreen.kt` zeigt `GermanPublicHolidayFilterControls` direkt in der
  expandierten Kalenderfilterleiste. Dort können Nutzer Feiertage lokal
  ein-/ausblenden und mehrere Bundesländer lokal auswählen.
- `GermanPublicHolidayPreferences.kt` speichert Android-Feiertagszustände
  getrennt nach Konto und zusätzlich pro Widget. `selectedStates` unterstützt
  bereits eine Menge, `calendarVisible` und die Widget-Sichtbarkeit sind
  zusätzliche lokale Schalter.
- `ProfileScreen.kt` bietet in Android bisher nur
  `publicHolidaysEnabled`. Die Bundesländer liegen nicht im Profilentwurf.
- `ProfileSettings.tsx` bietet im Web bereits einen Abschnitt in den
  Einstellungen, aber nur einen einfachen `german_state`-Dropdownwert.
- `CalendarClient.tsx` erzeugt Web-Feiertage mit genau einem
  `german_state`.
- Der gemeinsame TypeScript-Feiertagsgenerator akzeptiert aktuell genau einen
  `GermanState | null`, während die Android-Domänenlogik bereits
  `forYear(year, selectedStates: Set<String>)` unterstützt und gemeinsame
  Feiertage über Datum/Name dedupliziert.
- Das gemeinsame User-Schema, der Backend-User-Service/Repository, die
  PostgreSQL-Migration und `infrastructure/postgres/init.sql` modellieren
  `german_state` als einzelne `VARCHAR(2)`-Auswahl.
- `ApiClient.kt` und die Android-DTOs transportieren entsprechend nur
  `germanState: String?`.
- `MonthWidgetConfigureActivity.kt` verwendet dieselbe Filterkomponente sowohl
  für Monats- als auch Agenda-Widgets und speichert die Auswahl pro Widget.
- Die Kalenderdaten- und Monatskalender-Tests sowie die vorhandenen
  deutschen Feiertagsregeln liefern bereits eine gute Basis für
  Vereinigungsmengen, zeitabhängige Regeln und Deduplizierung.

## Alternativen und Abwägungen

1. **Neue pluralisierte Konto-Einstellung und kompatibles Legacy-Feld:** Die
   Bundeslandmenge wird kanonisch, vorhandene Einzelwerte werden migriert.
   Empfohlen, weil Web und Android dieselbe Mehrfachauswahl benötigen.
2. **Serverseitig weiter nur ein Bundesland speichern und Android lokal mehrere
   ergänzen:** Würde plattformübergreifend zu unterschiedlichen Ergebnissen
   führen und die bestätigte Konto-Synchronisierung verletzen.
3. **Pro Widget weiterhin eigene Auswahl:** Mehr Flexibilität, aber widerspricht
   dem bestätigten Ziel, die Konfiguration ausschließlich in den Einstellungen
   zu halten.
4. **Lokal nur den großen Button verschieben, aber Filterchip beibehalten:**
   Reduziert Platzbedarf nur teilweise und widerspricht der ausdrücklichen
   Entfernung der Feiertags-Filtersteuerung.

## Annahmen, Risiken und offene Punkte

- Ein bestehender Bundeslandwert darf nur als ein Element einer neuen Menge
  migriert werden; es darf nicht still angenommen werden, dass vorhandene
  Auswahl „alle Bundesländer“ bedeutet.
- Für Bestandsgeräte ist zu entscheiden, wie eine neu eingeführte serverseitige
  Bundeslandmenge mit einer lokal vorhandenen Auswahl zusammengeführt wird.
  Das Interview empfiehlt die lokale Android-Mehrfachauswahl als Startwert und
  die alte Einzel-Profilauswahl nur als Fallback. Der genaue technische
  einmalige Migrationsmechanismus bleibt Implementierungsdetail.
- Die API-Kompatibilität für ältere Android- oder Web-Versionen muss während
  der Migration erhalten oder bewusst versioniert werden.
- Kein ADR ist erforderlich: Die Änderung führt kein neues Systemmuster ein,
  sondern erweitert bestehende Profilpräferenzen und UI-Verwendung.

## Verifizierbare Abnahmekriterien

- [ ] Web und Android zeigen im Profil einen Feiertagsabschnitt mit
  Sichtbarkeitsschalter und Mehrfachauswahl aller 16 deutschen Bundesländer.
- [ ] Die Bundeslandauswahl ist in Web und Android dieselbe Kontoauswahl und
  bleibt nach Neuöffnung, App-/Seitenneustart und Wechsel zwischen Geräten
  erhalten.
- [ ] Leere Auswahl zeigt ausschließlich bundesweite gesetzliche Feiertage.
- [ ] Zwei ausgewählte Bundesländer zeigen die Vereinigungsmenge ihrer
  bundesweiten und bundeslandspezifischen Feiertage; ein gemeinsam geltender
  Feiertag erscheint pro Datum nur einmal.
- [ ] Die Android-Kalenderfilterleiste enthält nach der Änderung keine
  Feiertags- oder Bundeslandsteuerung mehr.
- [ ] Personen-, Kalender- und Aufgabenfilter funktionieren unverändert.
- [ ] Monats-, Wochen- und Tagesansicht verwenden nach erfolgreichem Speichern
  dieselbe neue Feiertagskonfiguration.
- [ ] Monats- und Agenda-Widget-Konfiguration enthält keine eigene
  Feiertagsauswahl mehr; bestehende und neue Widgets folgen den globalen
  Einstellungen.
- [ ] Nach Ausschalten sind Feiertage in Kalendern und Widgets verborgen; die
  Bundeslandmenge bleibt gespeichert. Nach erneutem Einschalten wird dieselbe
  Menge verwendet.
- [ ] Eine vorhandene lokale Android-Mehrfachauswahl wird übernommen. Fehlt sie,
  wird die bisherige Einzel-Bundeslandauswahl als einelementige Menge
  übernommen.
- [ ] Ein neuer Nutzer bzw. ein Nutzer ohne frühere Auswahl erhält
  `Feiertage anzeigen = an` und eine leere Bundeslandmenge.
- [ ] Änderungen gelten erst nach erfolgreichem Speichern; ein fehlgeschlagener
  Speichervorgang verändert die angezeigte Kalenderkonfiguration nicht
  unbeabsichtigt.
- [ ] Der Gesetzeskatalog aus `docs/german-public-holiday-rules.md` bleibt
  unverändert korrekt, einschließlich Berlin-Einmaltage und Ausschlüssen
  kommunal abhängiger Feiertage.

## Prüfplan

1. Gemeinsame Backend-/Schema-Tests für leere Menge, mehrere gültige Codes,
  ungültigen Code und Migration eines Einzelwerts ergänzen.
2. Integrationsfall für Lesen/Schreiben/Aktualisieren der Bundeslandmenge über
   den Profilendpunkt ergänzen.
3. Gemeinsame Feiertagsgenerator-Tests für Bundesländer-Vereinigung und
   Deduplizierung in TypeScript und Android prüfen.
4. Android-Compose-Tests für Profil-Mehrfachauswahl, deaktivierte Auswahl bei
   ausgeschaltetem Schalter und Entfernung aus der Kalenderfilterleiste
   ergänzen.
5. Web-Tests für Profil-Mehrfachauswahl, Speichern und Anzeige der vereinigten
   Feiertagsmenge ergänzen.
6. Migrationsfall mit vorhandener lokaler Android-Mehrfachauswahl, vorhandener
   Einzel-Auswahl und vollständig fehlender Auswahl testen.
7. Widget-Verifikation: bestehender und neuer Monats-/Agenda-Widget verwenden
   nach Profiländerung ohne eigene Konfiguration die globale Auswahl.
8. Geräte-/Browserprüfung durchführen: Speichern, Neuöffnen, Umschalten,
   Verbindungsfehler und Kalenderwechsel in Monats-/Wochen-/Tagesansicht.
9. Betroffene Android-Lint-/Unit-/Build-, Backend- und Web-/E2E-Prüfungen
   ausführen.

## Begriffe: Glossar-Snapshot

Lokaler, noch unveröffentlichter Glossarstand:

> **Public Holiday (Gesetzlicher Feiertag)**:
> A date designated by law as a public holiday in a jurisdiction. Its
> applicability may vary by jurisdiction.
> _Avoid_: Holiday (ambiguous), school holiday

> **Public Holiday Calendar (Feiertagskalender)**:
> An integrated, non-editable collection of public holidays shown alongside
> calendar events. It is not a shared or user-managed calendar.

> **Public Holiday State Selection (Feiertags-Bundeslandauswahl)**:
> A set of German federal states whose state-specific public holidays should be
> included in a user's public holiday calendar. An empty selection means
> nationwide public holidays only; it does not mean all states.

Der neue Eintrag ist in diesem Draft bereits lokal in `GLOSSARY.md` ergänzt,
aber weder commitet noch veröffentlicht.

## Geplante zusätzliche Issue-Kommentare

Kein Kommentar ist erforderlich. Der Interviewtranskript passt vollständig in
den Issue-Body. Der Screenshot wird standardmäßig nicht veröffentlicht; falls
der Nutzer ihn später ausdrücklich freigibt, ist ein separater redigierter
Kommentar möglich.

## Vollständiges verfügbares Interviewprotokoll

Die sichtbaren Fragen und Antworten werden nachfolgend in Reihenfolge
wiedergegeben. Strukturierte Nutzerfeldwerte stehen wörtlich in
Anführungszeichen. Die ausdrückliche Korrektur der ursprünglichen
Einzelauswahl bleibt als spätere Antwort sichtbar.

<details>
<summary>Interview: Originalnotiz, Q1–Q16 und Bestätigung</summary>

### Nutzer: Originalnotiz

„Feiertage und bundeslandauswahl zurück in die einstellungen. Werden konfiguriert und dann angezeigt. Keine filter möglichkeit, da sehr groß und platz wegnehmend. konfigoruation soll in die settings“

### Assistent: Runde 1 – Begriffe und Umfang

❓ **Q1 – Plattformumfang**: Soll diese Änderung ausschließlich die Android-App
betreffen und das bestehende Web-Verhalten unverändert lassen?

➡️ Empfehlung: Ja.

❓ **Q2 – Kalenderfilter entfernen**: Sollen im Android-Kalender sowohl der
Feiertags-Ein/Aus-Chip als auch die Bundeslandauswahl vollständig aus der
Filterleiste verschwinden?

➡️ Empfehlung: Ja.

❓ **Q3 – Konfiguration in Einstellungen**: Soll die Feierkonfiguration künftig
im Profil/Einstellungen aus genau einem Bundesland plus dem bestehenden Schalter
„Feiertage anzeigen“ bestehen (kein Bundesland = nur bundesweite Feiertage)?

➡️ Empfehlung: Ja.

❓ **Q4 – Android-Widgets**: Sollen Android-Kalender-/Agenda-Widgets dieselbe
globale Feiertagskonfiguration aus den Einstellungen übernehmen und ihre eigene
Feiertagsauswahl verlieren?

➡️ Empfehlung: Ja.

### Nutzer: A1–A4 zu Q1–Q4

- Q1: „web und android app“
- Q2: „Ja“
- Q3: „Ja“
- Q4: „Ja“
- Ergänzungen / Abweichungen: kein Wert angegeben

### Assistent: Runde 2 – Migration und Gültigkeit

❓ **Q5 – Ort in Einstellungen**: Soll Android dieselbe Struktur wie Web
erhalten: im Profil unter einem eigenen Abschnitt „Feiertage“, bestehend aus
Schalter „anzeigen“ und darunter der Bundeslandauswahl? Web behält diesen Ort
grundsätzlich bei.

➡️ Empfehlung: Ja.

❓ **Q6 – Zeitpunkt der Übernahme**: Soll die Änderung erst mit „Speichern“
wirksam werden; erst nach erfolgreichem Server-Save werden Kalender,
Web-Kalender und Widgets aktualisiert, statt sofort beim Umschalten im Formular?

➡️ Empfehlung: Ja.

❓ **Q7 – Migration bestehender Auswahl**: Soll die bisher serverseitig
gespeicherte Einzel-Bundeslandauswahl weiter gelten? Falls ein Gerät zusätzlich
mehrere lokal gewählte Bundesländer hat, soll diese Mehrfachauswahl verworfen
werden; bei vorhandener Einzelwahl wird sie übernommen, sonst bleiben nur
bundesweite Feiertage. Der alte lokale Kalender-Sichtbarkeitsschalter wird
ignoriert und durch den Profil-Schalter ersetzt.

➡️ Empfehlung: Ja.

❓ **Q8 – Betroffene Darstellungen**: Soll die globale Einstellung in Monat-,
Wochen- und Tagesansicht sowie Agenda-/Monats-Widget gelten? Die Anzeige selbst
bleibt wie bisher; nur Konfiguration und Vererbung ändern sich.

➡️ Empfehlung: Ja.

### Nutzer: A5–A8 zu Q5–Q8

- Q5: „Ja“
- Q6: „Ja“
- Q7: „Ja“
- Q8: „Ja“
- Ergänzungen / Abweichungen: kein Wert angegeben

### Assistent: Runde 3 – Konsistenz und Standardwerte

❓ **Q9 – Synchronisierte Einstellungsquelle**: Sollen Aktivierung und Bundesland
als Konto-Profilwerte im Server gespeichert werden, sodass Web und Android
dieselbe Konfiguration anzeigen?

➡️ Empfehlung: Ja.

❓ **Q10 – Standard für neue/ungewählte Konten**: Soll ein Konto ohne
gespeicherte Bundeslandauswahl standardmäßig deutsche bundesweite Feiertage
anzeigen (Schalter an, Bundesland „Kein Bundesland / nur bundesweit“)?

➡️ Empfehlung: Ja.

❓ **Q11 – Verhalten bei deaktivierten Feiertagen**: Wenn „Feiertage anzeigen“
ausgeschaltet wird, soll die Bundeslandauswahl erhalten bleiben, aber im
Einstellungsformular deaktiviert werden; beim erneuten Einschalten gilt
weiterhin das vorherige Bundesland?

➡️ Empfehlung: Ja.

❓ **Q12 – Wirkung nach erfolgreichem Speichern**: Sollen Kalender und Widgets
unmittelbar bzw. bei ihrer nächsten regulären Aktualisierung die neue globale
Konfiguration übernehmen, ohne zusätzliche Konfiguration oder App-Neustart?

➡️ Empfehlung: Ja.

### Nutzer: A9–A12 zu Q9–Q12

- Q9: „Ja“
- Q10: „Ja“
- Q11: „Ja“
- Q12: „Ja“
- Ergänzungen / Abweichungen: „es sollen weiterhin mehrere bundesländer ausgewählt werden können“

### Assistent: Runde 4 – Korrektur: Mehrfachauswahl und betroffene Daten

Hinweis: Die Ergänzung „es sollen weiterhin mehrere bundesländer ausgewählt
werden können“ korrigiert bewusst die frühere Einzelauswahl- und
Verwerfungsannahme aus Q3/Q7.

❓ **Q13 – Mehrfachauswahl bestätigen**: Stimmt es, dass sowohl Web als auch
Android in den Einstellungen mehrere Bundesländer gleichzeitig auswählen
dürfen; leer bedeutet nur bundesweite Feiertage und nicht „alle Bundesländer“?

➡️ Empfehlung: Ja.

❓ **Q14 – Gemeinsame Feiertage**: Soll ein gesetzlicher Feiertag, der in
mehreren ausgewählten Bundesländern gilt, nur einmal an dem Datum erscheinen;
die Gültigkeit bleibt als vereinigte Bundeslandzuordnung intern/bei Details
erhalten?

➡️ Empfehlung: Ja.

❓ **Q15 – Migration der bisherigen Auswahl**: Soll Android eine vorhandene
lokale Mehrfachauswahl in die neue kontoübergreifende Profileinstellung
übernehmen? Falls lokal keine Auswahl gespeichert ist, dient die bisherige
Einzel-Auswahl des Profils als Startwert.

➡️ Empfehlung: Ja.

❓ **Q16 – Web-Auswahl**: Soll Web in seinen Profileinstellungen dieselbe
Checkbox-/Mehrfachauswahl statt des heutigen einfachen Bundesland-Dropdowns
erhalten?

➡️ Empfehlung: Ja.

### Nutzer: A13–A16 zu Q13–Q16

- Q13: „Ja“
- Q14: „Ja“
- Q15: „Ja“
- Q16: „Ja“
- Ergänzungen / Abweichungen: kein Wert angegeben

### Assistent: Bestätigung des gemeinsamen Verständnisses

❌ Kein weiteres offenes Design-Dilemma – bitte bestätige nur noch das gemeinsame Verständnis.

Zusammenfassung:

1. Gilt für Web und Android.
2. Die Feiertagskonfiguration liegt im Profil/Einstellungen in einem eigenen
   Abschnitt: Sichtbarkeitsschalter plus Mehrfachauswahl deutscher Bundesländer.
3. Leere Auswahl bedeutet nur bundesweite Feiertage; mehrere ausgewählte
   Bundesländer erzeugen die Vereinigungsmenge der gesetzlich geltenden Feiertage.
4. Ein Feiertag, der in mehreren gewählten Bundesländern gilt, erscheint nur
   einmal am Datum.
5. Im Android-Kalender verschwinden Feiertagschip und Bundeslandauswahl
   vollständig aus der Filterleiste.
6. Android Agenda-/Monats-Widgets haben keine eigene Feiertagskonfiguration
   mehr; sie erben die globale Einstellung.
7. Aktivierung und Bundeslandmenge werden im Benutzerkonto serverseitig
   gespeichert und zwischen Web und Android synchronisiert.
8. Änderungen werden erst mit erfolgreichem „Speichern“ übernommen. Kalender
   und Widgets aktualisieren sich danach ohne Neustart/weitere Konfiguration.
9. Neue Konten oder keine Bundeslandauswahl: Feiertage an, nur bundesweite
   Feiertage.
10. Bei ausgeschalteter Anzeige bleibt die Bundeslandmenge erhalten; die Auswahl
    ist im Formular deaktiviert, die gleiche Auswahl gilt nach erneutem
    Einschalten.
11. Migration: vorhandene lokale Android-Mehrfachauswahl wird übernommen; fehlt
    sie, wird die bisherige Profil-Einzelwahl übernommen. Der alte lokale
    Kalender-Sichtbarkeitsschalter wird ignoriert.
12. Gilt in Monats-, Wochen- und Tagesansicht sowie Agenda- und Monats-Widget.

### Nutzer: Bestätigung

- Gemeinsames Verständnis bestätigt: „Ja“
- Korrekturen: kein Wert angegeben

</details>
