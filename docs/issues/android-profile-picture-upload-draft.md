# Issue-Draft: Android-Galerie-Upload des Konto-Profilbilds schlägt fehl

**Status:** Veröffentlicht als Issue #204. Keine Implementierungs- oder Abschlussfreigabe. Dieser neue Entwurf ersetzt den vorherigen lokalen Draft; dessen Interview, Log und Schlussfolgerungen wurden nicht übernommen.

**Issue:** https://github.com/Pr3st0n007/TimeLeaf/issues/204
**Zielrepository:** `Pr3st0n007/TimeLeaf` (`PRIVATE`, bei Veröffentlichung verifiziert).

## Vorgeschlagener Issue-Titel

Android: Galerie-Upload des Konto-Profilbilds schlägt in Development und Production fehl

## Originalnotiz

> Weiterhin kein upload eines profilbilds möglich. Bilder aus der galerie… Prüfe sowohl online als auch für development umgebung (siehe projekt config)

## Problem und Ziel

In der Android-App schlägt der Upload eines aus der Galerie ausgewählten Konto-Profilbilds fehl. Der Nutzer berichtet den Fehler sowohl für die Production- als auch für die Development-Umgebung. Ziel ist, den tatsächlichen Fehler im Galerie-Auswahl-, Bildverarbeitungs- und Uploadpfad zu finden und zu beheben, sodass ein gültiges Bild über die bestehende Avatar-API gespeichert wird. Ein bloßes Ändern der Fehlermeldung genügt nicht. [Q1/A1, Q2/A2, Q12/A12, Q13/A13, Q16/A16]

## Reproduktion und Verhalten

- **Schritte:** Android-App öffnen, Profil aufrufen, ein Bild aus der Galerie auswählen.
- **Häufigkeit:** Der Nutzer beschreibt den Fehler als über Production und Development hinweg auftretend; die Zahl der Versuche und Geräte ist nicht angegeben. [Q2/A2, Q3/A3, Q12/A12]
- **Ist:** Der Fehler erscheint laut Nutzer sofort nach der Bildauswahl. Der genaue UI-Wortlaut ist nicht bestätigt. [Q6/A6]
- **Development-Log-Beleg:** Das bereitgestellte Logcat zeigt einen erfolgreichen `GET /api/v1/users/me`, danach einen `PUT /api/v1/users/me/avatar`, der mit HTTP 500 beantwortet wird. Die Bildauswahl und der Beginn des HTTP-Uploads funktionieren demnach in diesem Development-Fall. Das Client-Log enthält keinen Backend-Stacktrace und belegt nicht die Ursache.
- **Production:** Ein Fehler wird vom Nutzer auch für Production berichtet. Es wurde entsprechend der Nutzerentscheidung keine Live-Verbindung hergestellt; dieses Verhalten ist kein unabhängig verifizierter Laufzeitbefund. [Q7/A7, Q12/A12, Q13/A13]
- **Soll:** Übliche, vom Gerät lesbare Galerie-Bilder werden kompatibel verarbeitet, erfolgreich über den bestehenden Endpunkt hochgeladen und unmittelbar als Konto-Profilbild angezeigt. Das Bild bleibt nach erneutem Öffnen der Profilseite und App-Neustart erhalten. Bei einem Fehler bleiben das bisherige Bild und eine verständliche Meldung mit erneutem Versuch verfügbar. [Q14/A14, Q15/A15]

## Bestätigtes Konzept und Umfang

**Im Umfang**

- Den Fehler im Android-Galerie-Auswahl- und Profilbild-Uploadpfad beheben.
- Übliche Galerie-Bildformate (JPEG/PNG und HEIC, soweit das Gerät sie decodieren kann) automatisch in ein zum bestehenden Backendvertrag passendes JPEG umwandeln. [Q14/A14]
- Den bestehenden Avatar-Endpunkt und die Development-/Release-Konfiguration untersuchen; Backendänderungen nur vornehmen, falls die ermittelte Ursache sie erfordert. [Q16/A16]
- Erfolg, Erhalt des bisherigen Bildes bei Fehlern sowie verständliche Meldung und Retry sicherstellen. [Q15/A15]
- Die Production- und Development-Konfiguration anhand des Repository-Codes vergleichen. Es werden keine Live-Verbindungen hergestellt. [Q13/A13, Q16/A16]

**Außerhalb des Umfangs**

- Kameraaufnahme; der Nutzer bestätigt, dass sie nicht implementiert ist und hier nicht ergänzt werden soll. [Q3/A3, Q9/A9]
- Eine eigenständige Web-Profilbildverwaltung.
- Neuer Crop-, Bildbearbeitungs- oder Galerie-Workflow.
- Unabhängige Prüfung der laufenden Production-Instanz.

## Lokale Codebefunde

Diese Befunde stammen aus dem aktuellen Workspace und sind keine Aussage über den Inhalt eines veröffentlichten Branches:

- `android/app/src/main/kotlin/com/timeleaf/ui/settings/ProfileScreen.kt` verwendet `ActivityResultContracts.PickVisualMedia()` für die Bildauswahl und ruft danach `ProfileViewModel.onAvatarPicked(uri)` auf. Die angezeigte Fehlermeldung ist allgemein.
- `android/app/src/main/kotlin/com/timeleaf/ui/settings/ProfileViewModel.kt` bereitet das Bild als JPEG auf, lädt `/api/v1/users/me` zur Sitzungsprüfung und sendet anschließend einen Multipart-`PUT` an `/api/v1/users/me/avatar`. Fehler enden in einem Fehlerstatus; das bisher gespeicherte Bild wird nicht vorzeitig ersetzt.
- `android/app/src/main/kotlin/com/timeleaf/util/AvatarImage.kt` liest den ausgewählten URI, dekodiert das Bild, skaliert proportional auf höchstens 512 Pixel an der längsten Kante und komprimiert als JPEG bis maximal 1 MiB.
- `packages/backend/src/users/users.routes.ts` implementiert `PUT /api/v1/users/me/avatar`. `packages/backend/src/users/users.service.ts` verlangt JPEG, höchstens 1 MiB und maximal 512 Pixel je Kante; unbekannte Fehler werden nicht als erfolgreiche Antwort behandelt.
- Bereits vorhandene fokussierte Tests sind in `android/app/src/test/kotlin/com/timeleaf/util/AvatarImageTest.kt`, `android/app/src/test/kotlin/com/timeleaf/ui/settings/ProfileViewModelTest.kt` und `packages/backend/tests/integration/users.test.ts`. Die ViewModel-Tests verwenden einen Fake-API-Client; der Backend-Integrationstest prüft den Endpunkt separat. Aus den vorhandenen Tests allein lässt sich der im Development-Log beobachtete HTTP 500 nicht erklären.
- `android/app/build.gradle.kts` setzt für Android-Debug standardmäßig die Emulator-Adresse `http://10.0.2.2:3000/`; die Release-Variante enthält keinen fest eingebauten API-Host. `SessionStore` verwendet die zur Laufzeit gespeicherte Serverbasis-URL, sofern vorhanden.
- `.devcontainer/devcontainer.json` leitet Backend-Port 3000 und Web-Port 3001 weiter. `infrastructure/docker-compose.yml` konfiguriert das lokale Backend auf Port 3000. Die vorhandenen Production-Hostwerte sind Beispielwerte; ein tatsächlicher Production-Hostname ist nicht als verifizierte Zieladresse dokumentiert.
- Die Web-Profilseite `apps/web/src/components/settings/ProfileSettings.tsx` bietet derzeit keinen Profilbild-Upload; Web-UI ist nicht Teil dieses Android-Bugs.

## Datenschutz und Grenzen der Diagnose

Der Nutzer bereitgestellte vollständige Logcat-Auszug wurde nicht in diesen Entwurf kopiert. Er enthält eine lokale Netzwerkadresse sowie Geräte-, System- und Paketinformationen. Stattdessen enthält der Issue-Body nur die notwendige, redigierte Zusammenfassung (GET 200; Avatar-PUT 500). Der vollständige Logcat-Inhalt ist in diesem Issue-Entwurf ausdrücklich ausgelassen und wird nicht als vollständiges Transkript ausgegeben. Ohne Backend-Stacktrace bleibt die technische Ursache offen.

Es wurde keine Production-Live-Verbindung und kein authentifizierter Avatar-Upload durch den Assistenten durchgeführt. Ein früher Readiness-Check im lokalen Devcontainer erfolgte, bevor der Nutzer die code-only-Grenze klärte; er war nicht authentifiziert und löste keinen Avatar-Upload aus. Danach wurden keine weiteren Live-Anfragen gestellt.

## Annahmen und offene Punkte

- Die konkrete Ursache des Development-HTTP-500 ist unbekannt. Die Client-Logs zeigen nicht, ob der Fehler beim Multipart-Parsing, der Bildvalidierung, der Datenbankoperation oder einer anderen Backendabhängigkeit entsteht; der Issue soll keine dieser Ursachen vorwegnehmen.
- Der Nutzer berichtet den Fehler in Production und Development; nur für den Development-Fall liegt der beschriebene HTTP-500-Logbeleg vor. Wegen der ausdrücklich gewünschten code-only-Prüfung wird Production nicht live verifiziert.
- Gerät, Android-Version, App-Version und die konkret ausgewählten Bilddateien wurden nicht benannt.
- Die Inhalte und Antworten des vorherigen lokalen Drafts gelten nicht als bestätigt und werden nicht übernommen.
- Es ist kein ADR vorgeschlagen: Der geplante Fix soll zunächst den Fehler in einem bestehenden Funktions- und API-Vertrag beheben, nicht eine neue, schwer umkehrbare Architekturentscheidung treffen.

## Alternativen und Abwägungen

1. **Ursache im bestehenden End-to-End-Pfad beheben (empfohlen):** Android-Bildverarbeitung, Multipart-Anfrage, Backendvalidierung und Speicherung gezielt gegen den belegten Fehler untersuchen. Der bestehende API-Vertrag bleibt bestehen, sofern die Diagnose keine zwingende Änderung erfordert.
2. **Nur die UI-Fehlermeldung ändern:** Würde den HTTP-500 und den fehlgeschlagenen Upload nicht beheben; ausgeschlossen.
3. **Neue Kamera- oder Web-Upload-Funktion ergänzen:** Würde den bestätigten Umfang erweitern; nicht Teil dieses Issues.
4. **Alle Uploads serverseitig neu entwerfen:** Nicht gerechtfertigt, solange der Fehler im bestehenden Fluss nicht eingegrenzt ist.

## Verifizierbare Abnahmekriterien

- [ ] Ein aus der Android-Galerie gewähltes JPEG kann verarbeitet und über den bestehenden Avatar-Endpunkt erfolgreich hochgeladen werden.
- [ ] Ein PNG und – sofern das Testgerät es unterstützt – ein HEIC-Bild werden ohne manuelle Konvertierung als kompatibles JPEG verarbeitet. Die Ausgabe hat höchstens 512 Pixel an der längsten Kante und höchstens 1 MiB.
- [ ] Ein erfolgreicher Upload ersetzt das Profilbild unmittelbar auf der Android-Profilseite; es bleibt nach erneutem Öffnen der Seite und App-Neustart erhalten.
- [ ] Bei einem ungültigen oder nicht decodierbaren Bild, einem Netzwerkfehler oder einem Serverfehler bleibt das bisherige Profilbild erhalten. Die UI zeigt einen verständlichen Fehler und ermöglicht einen erneuten Versuch ohne App-Neustart.
- [ ] Ein fokussierter Regressionstest deckt die diagnostizierte Ursache und den erfolgreichen Upload des kompatibel aufbereiteten Bildes ab; einschlägige Android- und Backendtests bestehen.
- [ ] Der Fix fügt weder Kameraaufnahme noch Web-Profilbildverwaltung oder einen neuen Crop-Workflow hinzu.
- [ ] Die Development-/Release-Serverkonfiguration ist anhand des Codes geprüft. Ein Production-Laufzeit-Upload bleibt mangels Live-Prüfung unbestätigt und wird nicht als bestanden behauptet.

## Prüfplan

1. Den Android-Pfad vom Fotoauswähler über URI-Lesen und JPEG-Aufbereitung bis zum Multipart-Request anhand des aktuellen Codes und fokussierter Tests prüfen.
2. Die bestehende Android-Aufbereitung mit JPEG, PNG und einem verfügbaren HEIC-Testbild prüfen; Dimensionen, JPEG-Format und Größenlimit verifizieren.
3. Den Backend-Avatar-Integrationstest ausführen und, sobald die Ursache identifiziert ist, einen fokussierten Regressionstest für genau diesen Fehler ergänzen.
4. Den erfolgreichen ViewModel/API-Vertrag sowie den Fehler-/Retry-Fall testen, insbesondere dass ein bestehendes Profilbild bei Fehlern unverändert bleibt.
5. Android- und Backend-Produktions-/Development-Konfiguration im Repository statisch vergleichen. Keine Production- oder Development-Live-Verbindung und kein echter Upload.

## Glossar-Snapshot

Lokaler Snapshot aus `GLOSSARY.md`; eine veröffentlichte Remote-Datei-URL wurde im code-only-Auftrag nicht geprüft:

> **Account Profile Picture (Konto-Profilbild)**: An image associated with an authenticated user account and used to visually represent that account to people who have permission to see it.
> _Avoid_: A managed person's profile picture, which represents a person profile without an account.

## Vollständiges verfügbares Interviewprotokoll

Die folgenden Runden stammen ausschließlich aus dieser neuen Interview-Session. Q6 enthält eine ausdrücklich ausgelassene Loganlage; deshalb wird dieser Abschnitt nicht als vollständig hinsichtlich des Logcat-Inhalts bezeichnet. Die alten Interviewfragen und Antworten aus dem ersetzten Draft wurden nicht übernommen.

<details>
<summary>Interview Q1–Q17 (Q6-Loganlage ausgelassen)</summary>

### Assistent: Runde 1

❓ **Q1 – Plattform und Build**: Welche App ist betroffen: Android (physisches Gerät oder Emulator; Android-Version; installierter Build/Version), Webbrowser oder beides? Empfehlung: Android-App auf Gerät/Emulator; Web nur, falls dort ebenfalls ein Profilbild-Upload erwartet wird.

❓ **Q2 – Aktuelle Reproduktion**: Bitte Schritte ab Profilseite und genau beschreiben, was nach Bildauswahl passiert: kehrt der Picker zurück, erscheint „Bild wird hochgeladen…“, eine Fehlermeldung oder gar nichts? Tritt es jedes Mal auf? Empfehlung: vorhandenes Verhalten wörtlich festhalten, ohne die Ursache vorwegzunehmen.

❓ **Q3 – Galerie-Bilder**: Welche Quelle/Formate wurden getestet (Galerie/Kamera/Google Fotos, JPG/PNG/HEIC), ungefähr welche Dateigröße/Auflösung, und scheitern alle oder nur bestimmte Bilder? Empfehlung: ein normales JPG und ein aktuelles Kamerabild unterscheiden.

❓ **Q4 – Online- und Entwicklungsumgebung**: Welcher konkrete Online-Server/App-Build und welcher Entwicklungsaufbau sollen geprüft werden? Bitte nur erreichbare Basis-URL/Hostnamen und ggf. ob Emulator oder physisches Gerät nennen, keine Zugangsdaten. Die Projektdateien enthalten nur Beispiel-Online-Hostnamen; Android Debug zielt standardmäßig auf den Emulator-Host 10.0.2.2:3000. Empfehlung: Online- und Debug-App mit demselben reproduzierbaren Bild-/Schrittpfad vergleichen.

❓ **Q5 – Vorhandener lokaler Entwurf**: Soll ich den vorhandenen lokalen Draft `docs/issues/android-profile-picture-upload-draft.md` als historischen Kontext übernehmen und nur Abweichungen bzw. den Online-/Dev-Vergleich neu bestätigen? Oder ist das ein anderer/neuer Vorfall? Empfehlung: als Fortsetzung behandeln, aber alle alten Annahmen anhand deiner aktuellen Angaben und des neuen Tests verifizieren.

### Nutzer: A1–A5

- A1: „android“
- A2: „Ich wöhle ein bIld aus meiner galrie zum uoplaod aus und bekomme infach die fehlermeldung, dass ein uoplkaoid nicht möglich war“
- A3: „galerie, kamera nicht implemntiert“
- A4: „rein der devcontainer und config“
- A5: „lösche die alten infos und schreibe eine komplett neue version“

### Assistent: Runde 2

❓ **Q6 – Fehlermeldung**: Wie lautet die Meldung exakt, und erscheint vorher kurz „Bild wird hochgeladen…“ oder kommt der Fehler sofort nach der Auswahl? Wenn möglich: Screenshot oder genauer Ablauf, bitte ohne Kontodaten. Empfehlung: sichtbaren Wortlaut und Zeitpunkt genau dokumentieren.

❓ **Q7 – Was bedeutet „online“?**: Meinst du mit Online die tatsächlich bereitgestellte Live-Instanz (Produktivserver), oder nur einen Internet-/Netzwerkzugriff der App? Das Workspace-Config enthält aktuell nur Beispiel-Hostnamen. Wenn Live-Instanz gemeint ist: nenne bitte nur den erreichbaren Hostnamen/URL und ob der Debug-Build dort angemeldet ist; keine Zugangsdaten senden. Empfehlung: Live- und Dev-Server getrennt prüfen; falls kein echter Host konfiguriert ist, die Online-Prüfung als blockiert dokumentieren statt Beispielwerte aufzurufen.

❓ **Q8 – Gerät und Entwicklungsbuild**: Auf welchem Android-Gerät oder Emulator und welcher Android-Version tritt es auf? Welche App-Variante/Version ist installiert (Development/debug oder Release)? Empfehlung: zunächst den Development/debug-Build im konfigurierten Devcontainer mit einem Emulator verwenden; bei physischem Gerät bitte sagen, welche Backend-Adresse der Build tatsächlich nutzt.

❓ **Q9 – Umfang der Reparatur**: Soll dieser neue Vorfall ausschließlich die Galerie-/Fotoauswahl für das Konto-Profilbild betreffen, ohne eine nicht vorhandene Kameraaufnahme-Funktion hinzuzufügen? Empfehlung: Ja; Kamera-Integration bleibt außerhalb, solange du sie nicht ausdrücklich möchtest.

### Nutzer: A6–A9

- A6: „Der Fehler kommt sofort. Hier sind die Logs:“ **[Der vollständige Logcat-Auszug wurde aus Datenschutzgründen ausgelassen; stattdessen wird im Issue-Body nur die redigierte HTTP-Zusammenfassung wiedergegeben.]**
- A7: „ich meine mit online die prod umgebung“
- A8: „überall“
- A9: „ja“

### Assistent: Runde 3

❓ **Q10 – Log-Umgebung und Produktionsziel**: Aus welcher Umgebung stammt genau dieses Log (Devcontainer/Development oder Produktion)? Für eine Online-Prüfung: Wie lautet der echte erreichbare Produktions-Web-/API-Hostname? Bitte keine Zugangsdaten senden. Wenn der Host nicht genannt werden kann, soll die Online-Prüfung auf sichere öffentliche Erreichbarkeit/Health begrenzt und der authentifizierte Upload als nicht verifiziert markiert werden? Empfehlung: Ja; den Upload nur im Devcontainer selbst testen, falls kein sicherer Zugriff auf ein Testkonto besteht.

❓ **Q11 – Bedeutung von „überall“**: Meinst du mit „überall“, dass der Upload sowohl in Produktion als auch in Development fehlschlägt, oder hast du ihn auf mehreren Android-Geräten/Builds geprüft? Bitte möglichst konkret trennen (Umgebung, Geräte/Builds). Empfehlung: aktuell nur das aus den Logs belegte Development-Problem als reproduziert festhalten, bis die Produktions-/Gerätefälle bestätigt sind.

### Nutzer: A10–A11

- A10: „android logcat. connected to local dev backend envrionemnt“
- A11: „ja“

### Assistent: Runde 4

❓ **Q12 – Wo ist der Fehler bestätigt?**: Was bedeutet „überall“ konkret? Wähle/erkläre: (a) Upload in Produktion UND lokalem Devcontainer selbst getestet und in beiden fehlgeschlagen; (b) nur lokal getestet, Produktion soll erst geprüft werden; (c) auf mehreren Android-Geräten/Builds getestet; oder etwas anderes. Empfehlung: (b), denn die vorliegenden Logs belegen bislang nur den lokalen Dev-Backend-Fehler.

❓ **Q13 – Produktionshost**: Wie lautet der echte öffentliche Produktions-Web-/API-Hostname, den ich für eine nicht authentifizierte Erreichbarkeitsprüfung verwenden darf? Bitte keine Zugangsdaten senden. Falls du ihn nicht angeben möchtest oder die App nicht öffentlich erreichbar ist, antworte „nicht verfügbar“; dann bleibt die unabhängige Produktionsprüfung offen und der Issue-Entwurf kennzeichnet das ausdrücklich. Empfehlung: Hostname nennen oder als nicht verfügbar markieren, statt den Beispielhost aufzurufen.

### Nutzer: A12–A13

- A12: „a“
- A13: „prüfe nur code aus dem repo, lkeine live connection“

### Assistent: Runde 5

❓ **Q14 – Unterstützte Galerieformate**: Soll die Android-App übliche Galerie-Bildformate (mindestens JPG/JPEG und PNG, HEIC soweit das Gerät sie decodieren kann) automatisch in ein backend-kompatibles JPEG umwandeln, ohne manuelle Konvertierung? Empfehlung: Ja; die bestehende Implementierung ist bereits auf JPEG-Konvertierung ausgelegt.

❓ **Q15 – Erfolgs- und Fehlerverhalten**: Soll nach erfolgreichem Upload das neue Konto-Profilbild sofort auf der Android-Profilseite sichtbar und nach erneutem Öffnen/App-Neustart erhalten sein; bei Fehler soll das bisherige Bild bleiben und die App eine verständliche Meldung mit erneutem Versuch zeigen? Empfehlung: Ja; dadurch wird ein Serverfehler nicht als Erfolg dargestellt oder das bisherige Bild verloren.

❓ **Q16 – Reparatur- und Prüfungsumfang**: Passt folgender Umfang: Ursache des echten Android-Galerie-Uploads finden und reparieren, bestehende Avatar-API nur ändern, falls zwingend nötig, kein Kamera-/Web-Feature; fokussierte Android-/Backend-Tests und Prüfung der dev/prod-Konfiguration per Repository-Code, aber keine Live-Verbindung? Empfehlung: Ja; ein kosmetischer Wechsel des generischen Fehlers ohne erfolgreiche Upload-Reparatur reicht nicht.

### Nutzer: A14–A16

- A14: „ja“
- A15: „deine Empfehlung“
- A16: „ja“

### Assistent: Runde 6

❓ **Q17 – Gemeinsames Verständnis**: Ist dieses Verständnis vollständig und korrekt? Bei „Ja“ erstelle ich daraus eine **neue** lokale Issue-Fassung anstelle der alten Draft-Inhalte und zeige dir den vollständigen Entwurf samt Interviewtranskript und Datenschutz-Hinweisen zur Freigabe. Das ist noch keine Freigabe zur Veröffentlichung oder Implementierung.

### Nutzer: A17

- A17: „Ja“

</details>
