# Android: Konto-Profilbild kann nicht hochgeladen werden

## Veröffentlichungsfreigabe und Datenschutz

**Zur Veröffentlichung freigegeben. Keine Implementierungs- oder
Abschlussfreigabe.**

Vorgesehenes Zielrepository: `Pr3st0n007/TimeLeaf` (`PRIVATE`).

Das bereitgestellte Log enthält unter anderem die interne Serveradresse
`10.0.0.23`, Geräte-/Systeminformationen und sichtbare Paketnamen. Im privaten
Repository ist das weniger öffentlich als in einem öffentlichen Issue, sollte
aber trotzdem nur nach ausdrücklicher Freigabe vollständig oder redigiert
veröffentlicht werden. Die nachstehende Fassung veröffentlicht das rohe Log
noch nicht. Dadurch fehlen im vorgeschlagenen Issue-Body zurzeit bewusst die
vollständigen 227 Logzeilen; eine Veröffentlichung dieses Drafts darf erst nach
der Entscheidung erfolgen, ob diese als redigierter Auszug, vollständiger
kommentierter Anhang oder gar nicht veröffentlicht werden.

## Originalnotiz

> profile picture upload is not working
>
> backend log

Zur Notiz wurden ein 227 Zeilen langes Log und ein Screenshot der
Android-Profilauswahl bereitgestellt. Das Log zeigt jedoch überwiegend
Android-/Systemmeldungen; im vorliegenden Abschnitt ist kein Backend-Upload
des Profilbilds sichtbar. Der Screenshot zeigt die Profilseite mit einem
Initialenplatzhalter und dem Kamera-Button, nicht die spätere Fehlermeldung.

## Problem und Ziel

Beim Versuch, über den Kamera-Button ein Konto-Profilbild auszuwählen, funktioniert
keines der vom Nutzer gewählten Bilder. Nach der Auswahl sieht die Android-
Profilseite unverändert aus.

Ziel ist, dass übliche Bilder aus dem Android-Fotoauswähler serverseitig als
Konto-Profilbild gespeichert werden, ohne dass der Nutzer sie zuvor selbst in
JPEG-, Größen- oder Auflösungsanforderungen konvertieren muss. Nach erfolgreichem
Upload soll das neue Bild sofort sichtbar und persistent sein. Bei Fehlern soll
das bisherige Bild unverändert bleiben und die App eine verständliche Meldung mit
einem erneuten Versuch anbieten.

### Reproduktion und Verhalten

- **Schritte:** Android-App öffnen → Einstellungen → Profil → Kamera-Symbol →
  beliebiges Bild auswählen. [Q1/A1]
- **Häufigkeit:** Bei jeder Bildauswahl reproduzierbar; nach den vorliegenden
  Antworten funktioniert keines der getesteten Bilder. [Q1/A1, Q3/A3]
- **Ist:** Der System-Fotoauswähler öffnet sich und die App erhält wieder den
  Fokus, danach bleibt die Profilansicht unverändert. Im bereitgestellten
  Zeitraum ist weder eine `PUT /api/v1/users/me/avatar`- noch eine
  begleitende `GET /api/v1/users/me`-Anfrage sichtbar. [Q4/A4]
- **Soll:** Das gewählte Bild wird verarbeitet und hochgeladen; währenddessen
  ist ein Upload-Zustand sichtbar. Anschließend erscheint das neue Bild sofort
  in der Profilansicht und bleibt dauerhaft gespeichert. [Q5/A5, Q10/A10]
- **Fehlerfall:** Das bisherige Bild bleibt erhalten, es erscheint eine
  verständliche Fehlermeldung, und ein erneuter Versuch funktioniert ohne
  App-Neustart. [Q10/A10, Q12/A12]

## Bestätigtes Konzept

- **Plattformumfang:** Nur die Android-App. Web und Backend werden ausschließlich
  dort berücksichtigt, wo die Android-Funktion davon abhängt. [Q2/A2, Q6/A6,
  Q12/A12]
- Die App akzeptiert übliche Bildformate des Android-Fotoauswählers, sofern sie
  das Android-System decodieren kann, und erstellt daraus intern eine
  kompatible JPEG-Version mit passender Größe. [Q7/A7]
- Das Bild wird proportional skaliert. Die runde Profilansicht beschneidet es
  zentriert. Ein zusätzlicher Crop-Dialog wird nicht eingeführt. [Q8/A8]
- Bei einem fehlgeschlagenen oder unterbrochenen Upload bleibt das bisherige
  Konto-Profilbild erhalten; kein nur lokal simuliertes Bild wird als dauerhaft
  hochgeladen dargestellt. [Q5/A5, Q10/A10, Q12/A12]
- Die ursprüngliche Antwort zu Q9 wurde in Q11 ausdrücklich als Antwort aus
  einem anderen Chat zurückgenommen. Konkurrierende Profilbildversionen oder
  eine Merge-/Konfliktauswahl sind daher nicht bestätigt und nicht Teil dieses
  Umfangs. [Q11/A11]

## Umfang und Ausschlüsse

Im Umfang:

- Auswahl und Verarbeitung von Konto-Profilbildern in Android.
- Bildkonvertierung und Größenbegrenzung vor dem Upload.
- Multipart-Upload und Sitzungsbehandlung für den bestehenden Avatar-Endpunkt.
- Sofortige und persistente Anzeige des hochgeladenen Bildes auf der
  Android-Profilseite.
- Verständliche Lade-/Fehler-/Retry-Zustände unter Beibehaltung des bisherigen
  Bildes.

Außerhalb des Umfangs:

- Web-Profilbildverwaltung als eigenständige Funktion. [Q2/A2]
- Andere Darstellungen wie Teilnehmerlisten, Kommentare oder Aufgaben. [Q6/A6]
- Ein neuer Crop-, Bildbearbeitungs- oder Galerie-Workflow. [Q8/A8]
- Eine Concurrent-Conflict-/Merge-Auswahl zwischen Geräten.
- Änderungen an der Definition oder Sichtbarkeit anderer Personenbilder.

Diese Bestätigung und eine spätere Issue-Veröffentlichung sind weder
Implementierungs- noch Abschlussfreigabe.

## Lokale Codebefunde

Stand: lokaler Arbeitsstand untersucht; nicht als gegen den veröffentlichten
Hauptbranch verifiziert auszugeben. Die fremden Änderungen in
`CalendarSpanBars.kt` und `WeekView.kt` bleiben unangetastet.

- `ProfileScreen.kt` verwendet `PickVisualMedia()` und ruft nach einer
  Auswahl `ProfileViewModel.onAvatarPicked(uri)` auf. Der Bildschirm zeigt
  einen Upload-Zustand sowie eine allgemeine Fehlermeldung.
- `ProfileViewModel.kt` bereitet das Bild vor, prüft anschließend die
  aktive Sitzung, ruft `getUsersMe()`, erstellt einen JPEG-Multipart-Teil und
  ruft `uploadUserAvatar(...)` auf. Nicht lesbare Bilder, Uploadfehler und
  Sitzungserneuerungen sind grundsätzlich mit einem Fehler-/Abbruchstatus
  modelliert.
- `LocalAvatarStore.kt` liest den `content://`-URI über den `ContentResolver`
  und ruft `AvatarImage.compressToJpeg(...)` auf.
- `AvatarImage.kt` dekodiert mit Subsampling, skaliert proportional auf maximal
  512 Pixel pro Kante und komprimiert als JPEG.
- `ApiClient.kt` definiert den Avatar-Upload als `@Multipart @PUT` mit expliziter
  URL und `Authorization`-Header.
- `NetworkModule.kt` behandelt markierte Avatar-Uploads mit ihrem ursprünglichen
  URL-/Sitzungskontext gesondert und verhindert für sie den normalen
  401-Authenticator-Retry.
- Der Backend-Endpunkt `PUT /api/v1/users/me/avatar` akzeptiert Multipart-JPEG,
  maximal 1 MiB und maximal 512 Pixel pro Kante. Das Backend speichert das Bild
  und liefert eine versionierte private URL zurück.
- `ProfileViewModelTest.kt` enthält erfolgreiche Uploads, Uploadfehler und
  nicht dekodierbare Bilder auf Fake-Ebene. Es gibt keine Abdeckung des realen
  Android-`content://`-URI-/Picker-Pfads oder des OkHttp-/Retrofit-Flows gegen
  den bestehenden Endpoint.
- Im bereitgestellten Log ist die Rückkehr vom Fotoauswähler nach
  `23:39:13` sichtbar. Danach erscheinen normale Sync-, Kalender- und
  Benachrichtigungsanfragen, aber kein Avatar-Upload und keine Avatar-Fehlermeldung.
  Das beweist die Ursache nicht; es begrenzt jedoch den zu untersuchenden Pfad
  auf Auswahl, Bildlesung, Vorabprüfung und Beginn des Uploads.

## Annahmen und offene Punkte

- Die Auswahl-/Upload-Funktion soll typischen Galerieinhalt unabhängig von
  dessen Ausgangsformat verarbeiten, soweit Android ihn decodieren kann.
  [Q7/A7, Q12/A12]
- Es gibt keinen gewünschten zusätzlichen Crop-Schritt. [Q8/A8]
- Die konkrete technische Ursache ist noch unbekannt; insbesondere liefert der
  bereitgestellte Ausschnitt keinen sichtbaren Backend-Fehler.
- Die Geräte-/Build-Angabe und genaue Bildquelle/-größe wurden nicht genannt.
  Die Akzeptanz bleibt trotzdem geräte- und bildübergreifend, weil „nichts geht“
  als Antwort auf Q3 bestätigt wurde.
- Ein ADR ist nicht erforderlich: Die gewünschte Änderung betrifft eine
  bestehende Upload-Funktion und erfordert keine neue langfristige
  Architekturentscheidung.

## Alternativen und Abwägungen

1. **Bestehenden Flow reparieren:** Fotoauswähler beibehalten, Android-Bild
   verarbeiten, bestehenden serverseitigen Avatar-Endpunkt verwenden. Geringste
   Änderung und empfohlen.
2. **Server soll beliebige Formate und große Bilder verarbeiten:** Höhere
   Backend-Last, späterer Datenschutz-/Speicheraufwand und größere Angriffsfläche;
   unnötig, wenn die App bereits verkleinert und konvertiert.
3. **Crop-Dialog einführen:** Bessere direkte Komposition, aber zusätzlicher
   Design-/Interaktionsumfang. Durch Q8/A8 ausgeschlossen.
4. **Offline nur lokal zwischenspeichern:** Würde einen Erfolg vortäuschen und
   später eine zusätzliche Queue-/Sync-Semantik benötigen. Nicht Teil der
   bestätigten Anforderung.

## Verifizierbare Abnahmekriterien

- [ ] Ein normales Galerie-JPEG kann über den Android-Fotoauswähler ausgewählt
  und erfolgreich hochgeladen werden.
- [ ] Ein typisches aktuelles Smartphonefoto sowie mindestens ein weiteres von
  Android unterstütztes Format (z. B. PNG oder HEIC, falls vom Testgerät
  verfügbar) werden vor dem Upload kompatibel verarbeitet. [Q7/A7]
- [ ] Während des Uploads ist ein Ladezustand sichtbar; der
  Kamera-Auswahlbutton ist nicht parallel bedienbar. [Q10/A10]
- [ ] Nach erfolgreicher Antwort erscheint das Konto-Profilbild sofort auf der
  Android-Profilseite, ohne Neustart oder erneute Auswahl. [Q5/A5, Q10/A10]
- [ ] Das Bild bleibt nach Verlassen/erneutem Öffnen der Profilseite, nach einem
  App-Neustart und bei erneutem Laden der Profildaten erhalten. [Q10/A10]
- [ ] Bei nicht lesbarer/ungültiger Datei bleibt das bisherige Bild erhalten,
  die App zeigt eine verständliche Fehlermeldung, und ein neuer Versuch ist
  möglich. [Q10/A10]
- [ ] Bei Offline-/Netzwerkfehler bleibt das bisherige Bild erhalten, die App
  zeigt eine verständliche Fehlermeldung, und ein neuer Versuch benötigt keinen
  App-Neustart. [Q10/A10, Q12/A12]
- [ ] Der Upload erzeugt höchstens ein kompatibles JPEG mit 512 Pixeln längster
  Kante und maximal 1 MiB Nutzlast entsprechend dem bestehenden Backendvertrag.
- [ ] Nach einem erfolgreichen Upload hat die App keinen veralteten
  Initialenplatzhalter oder alten Cache-Fehlerstatus.
- [ ] Andere Profilbilddarstellungen außerhalb der Profilseite werden nicht als
  Bestandteil dieses Bugs abgenommen. [Q6/A6]
- [ ] Web, Backendvertrag und Datenmodell werden nur bei einer zwingenden
  Abhängigkeit angepasst; keine neue öffentliche API wird ohne erneute
  Freigabe eingeführt. [Q2/A2]

## Prüfplan

1. Den realen Android-`PickVisualMedia`-Rückgabepfad mit mindestens JPEG und
   einem typischen Kamerabild reproduzieren.
2. Die tatsächlichen Schritte vom `content://`-URI über Dekodierung,
   Dimensionsberechnung, JPEG-Komprimierung, Multipart-Erzeugung und HTTP-
   Anfrage instrumentiert beziehungsweise in Tests sichtbar machen.
3. Backend-Integrationstest des bestehenden Avatar-Endpunkts mit der von Android
   erzeugten Byteform verwenden und Fehlercodes bzw. Antwortform vergleichen.
4. Einen Lade-, Erfolgs-, ungültig-/nicht-lesbar-, Offline-/Netzwerk- und
   Retry-Fall als fokussierte Android-Tests abdecken.
5. App auf einem Gerät oder Emulator prüfen: sofortige Anzeige, erneutes
   Öffnen der Profilseite, App-Neustart und Erhalt des alten Bildes bei Fehler.
6. Die kleinste betroffene Android-Testgruppe sowie Lint/Kompilierung ausführen.
   Keine Voll-Backend- oder Web-Regressionstests ausführen, sofern keine
   Änderungen an diesen Flächen erforderlich sind.

## Begriffe: Glossar-Snapshot

Quelle: `GLOSSARY.md`, bestehender lokaler Repository-Inhalt. Die entsprechende
Datei ist im Zielrepository vorhanden; die konkrete Release-/Branch-Zuordnung
wird erst bei Veröffentlichung geprüft.

> **Account Profile Picture (Konto-Profilbild)**:
> An image associated with an authenticated user account and used to visually
> represent that account to people who have permission to see it.
> _Avoid_: A managed person's profile picture, which represents a person profile
> without an account.

## Geplanter zusätzlicher Issue-Kommentar

### Kommentar 1: Rohlog (redigierter Auszug freigegeben)

Das vollständige, 227-zeilige Rohlog liegt nur als lokale Eingabe vor. Es enthält
interne Netzwerk- und Systeminformationen. Vorgeschlagene Varianten:

1. **Redigierter Auszug:** Nur Zeit, `PhotoPicker` → `MainActivity`, relevante
   OkHttp-Anfragen/Antworten und Avatar-Fehler behalten; `10.0.0.23`,
   Geräte-/Task-Details und nicht relevante Paket-/Fensterlogs entfernen.
2. **Vollständiger Kommentar:** Rohlog unverändert im privaten Issue posten.
3. **Kein Log:** Nur den analytischen Befund im Issue-Body belassen.

Freigegeben wurde Option 1 für das private, aber teamseitig sichtbare Repository.
Der Kommentar wird als redigierter Auszug ausdrücklich bezeichnet und ist kein
vollständiges Originalprotokoll.

## Vollständiges verfügbares Interviewprotokoll

Die sichtbaren Interviewfragen und Nutzerantworten stehen nachfolgend in
Reihenfolge. Antworten sind wörtlich als strukturierte Feldwerte wiedergegeben;
die korrigierte Q9-Antwort bleibt als spätere Korrektur sichtbar. Das bereitgestellte
Rohlog ist oben aus Datenschutzgründen nur beschrieben, nicht vollständig
reproduziert.

<details>
<summary>Interview: Q1–Q12, einschließlich Korrektur und Bestätigung</summary>

### Assistent: Runde 1

Interview Runde 1 — ich dokumentiere das Problem vorerst nur; es wird noch
nichts geändert.

❓ **Q1 – Reproduktion**: Tritt der Fehler reproduzierbar immer auf, oder nur bei
bestimmten Bildern/Geräten? Bitte kurz die Schritte nennen, beim besten Wissen
auch App-Version bzw. Build. Ja akzeptiert die Annahme „bei jeder Bildauswahl
reproduzierbar“.
➡️ Empfehlung: Als aktuell bekannten Reproduktionsfall „Konto → Einstellungen →
Profil → Kamera-Symbol → Bild wählen“ festhalten.

❓ **Q2 – Plattform und Umfang**: Ist ausschließlich die Android-App betroffen,
oder soll das Konto-Profilbild auch in Web/API-Verwendung geprüft und als Ziel
abgedeckt werden? Ja akzeptiert „ausschließlich Android“.
➡️ Empfehlung: Den Issue zunächst auf Android begrenzen; Backend und Web nur
insoweit berücksichtigen, wie Android darauf angewiesen ist.

❓ **Q3 – Bildquelle und -format**: Was wurde ausgewählt (z. B. Kameraaufnahme,
Samsung Galerie/Downloads, Google Fotos, HEIC, JPG, PNG, ungefähre
Auflösung/Dateigröße), und funktionieren andere Bilddateien? Ja akzeptiert die
Annahme „mehrere normale Galerie-JPEGs scheitern ebenfalls“.
➡️ Empfehlung: Mindestens ein normales JPEG und ein aktuelles Handyfoto als
reproduzierende Testfälle dokumentieren.

❓ **Q4 – Beobachtetes Verhalten nach Auswahl**: Was ist nach dem Auswählen
sichtbar? Bleibt das bisherige L, erscheint „Bild wird hochgeladen …“, die
Fehlermeldung, oder kehrt die Ansicht nur unverändert zurück? Ja akzeptiert
„Ansicht kehrt unverändert zurück und es ist kein Upload sichtbar“.
➡️ Empfehlung: Screenshot/aktuelles Verhalten so wörtlich festhalten; zusätzlich
notieren, ob Neustart/erneutes Öffnen etwas ändert.

❓ **Q5 – Erwartete Erfolgs- und Fehlersemantik**: Soll bei Erfolg das Bild sofort
im Profil erscheinen und bestehen bleiben, während bei Fehler das bisherige Bild
unverändert bleibt und eine konkrete verständliche Meldung erscheint? Ja
akzeptiert genau dieses Verhalten.
➡️ Empfehlung: Ja; außerdem ist ein erneuter Versuch ohne App-Neustart Teil des
erwarteten Verhaltens.

❓ **Q6 – Betroffene Darstellung**: Muss das Profilbild nur auf der Profilseite
oder zusätzlich an anderen Stellen (z. B. Teilnehmerlisten, Kommentare oder
Aufgaben) aktualisiert werden? Ja akzeptiert „in diesem Bug nur die Profilseite;
andere Stellen bleiben ausdrücklich außerhalb des Umfangs“.
➡️ Empfehlung: Erstprofilansicht als Abnahmekriterium, andere Darstellungen nur
als spätere, separate Anforderung.

### Nutzer: A1–A6 zu Q1–Q6

- Q1: „ja“
- Q2: „Ja“
- Q3: „nichts geht“
- Q4: „es sieht alles aus wie vorher“
- Q5: „das bild soll halt hochgeladen werden“
- Q6: „Ja“

### Assistent: Runde 2

Interview Runde 2 — auf Basis deiner Antworten.

**Festgehalten:** Konto-Profilbild ist der bereits definierte Glossarbegriff;
reproduzierbarer Pfad ist „Profil → Kamera-Symbol → beliebiges Bild wählen“;
alle bisher getesteten Bilder scheitern; nach Auswahl sieht alles unverändert
aus; Plattformumfang ist Android; Abnahme zunächst auf der Profilseite.

❓ **Q7 – Akzeptierte Eingaben**: Soll die App alle üblichen Bildformate des
Android-Fotoauswählers akzeptieren und intern zu einer kompatiblen JPEG-Version
skalieren (z. B. auch PNG oder HEIC-Fotos), sofern Android das Bild decodieren
kann? Ja akzeptiert genau das.
➡️ Empfehlung: Ja. Der Nutzer soll nicht selbst in JPEG/512 px/unter 1 MB
konvertieren müssen.

❓ **Q8 – Zuschneiden und Seitenverhältnis**: Reicht es, das Bild proportional zu
skalieren und in der runden Darstellung zentriert zu beschneiden, ohne einen
separaten Crop-Dialog? Ja akzeptiert diesen einfachen Ablauf.
➡️ Empfehlung: Ja, damit der Bug-Fix nicht automatisch einen neuen
Bildbearbeitungs-Workflow einführt.

❓ **Q9 – Offline- und Netzwerkfehler**: Wenn kein Netzwerk oder der Server nicht
erreichbar ist, soll das Hochladen fehlschlagen, das bisherige Bild erhalten
bleiben und eine verständliche Fehlermeldung mit erneutem Versuch erscheinen,
statt das Bild lokal nur für die aktuelle Sitzung vorzutäuschen? Ja akzeptiert
dieses Verhalten.
➡️ Empfehlung: Ja; Upload ist serverseitig, daher keine stille lokale Ersatzanzeige
und kein stiller Verlust.

❓ **Q10 – Abnahmekriterien**: Reicht folgende Abnahme: (1) ausgewähltes Bild wird
direkt in der Profilansicht angezeigt, (2) „Hochladen“ ist währenddessen
sichtbar, (3) es bleibt nach Verlassen/erneutem Öffnen und App-Neustart erhalten,
(4) bei ungültiger oder nicht lesbarer Datei bzw. Netzwerkfehler bleibt das alte
Bild und die App zeigt eine Fehlermeldung, (5) ein neuer Versuch funktioniert
ohne Neustart? Ja akzeptiert alle fünf Kriterien.
➡️ Empfehlung: Ja, einschließlich eines normalen JPEGs und mindestens eines
typischen Smartphone-Fotos.

### Nutzer: A7–A10 zu Q7–Q10

- Q7: „Ja“
- Q8: „Ja“
- Q9: „wenn es konflikte gibt sollen diese schön dargestellt werden“
- Q10: „Ja“

### Assistent: Runde 3

Interview Runde 3 — nur dieser Begriff ist noch zu klären.

❓ **Q11 – Bedeutung von „Konflikte“**: Meinst du damit (A) normale
Upload-/Validierungs-/Netzwerkfehler, die schön und verständlich mit „Erneut
versuchen“ dargestellt werden, oder (B) einen echten gleichzeitigen
Änderungsfall, bei dem zwei Geräte dasselbe Konto-Profilbild ändern und die App
zwischen den Versionen entscheiden lässt? Ja akzeptiert Option A.
➡️ Empfehlung: Option A. Einen echten Merge-/Auswahlprozess für konkurrierende
Profilbilder würde Umfang und Datenmodell deutlich erweitern und sollte nur bei
ausdrücklichem Bedarf Teil dieses Issues sein.

❓ **Q12 – Gemeinsames Verständnis bestätigt**: Ist damit unsere gemeinsame
Anforderung vollständig: Android akzeptiert übliche Bilder aus dem
Fotoauswähler, verarbeitet sie proportional, lädt sie serverseitig hoch, zeigt
das neue Konto-Profilbild sofort und dauerhaft auf der Profilseite, erhält bei
Fehlern das alte Bild, zeigt Fehler/Retries verständlich an und benötigt keine
zusätzliche Crop-Funktion? Ja bestätigt das gemeinsame Verständnis; nach deiner
Bestätigung wird der nächste Schritt erst die vollständige Issue-Ausarbeitung
zur erneuten Freigabe sein.
➡️ Empfehlung: Ja.

### Nutzer: A11–A12 zu Q11–Q12

- Q11: „Question:

  Q9 – Offline-/Netzwerkfehler

  vergiss meine antwort dazu. sie war für einen anderen chat“
- Q12: „Ja“

</details>
