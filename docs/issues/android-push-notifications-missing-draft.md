# Entwurf: Android-Push-Benachrichtigungen fehlen bei Einträgen im Posteingang

> **Status:** Lokaler Entwurf. Noch nicht veröffentlicht; keine Implementierungs-
> oder Abschlussfreigabe.
>
> **Zielrepository:** `Pr3st0n007/TimeLeaf`
>
> **Sichtbarkeit:** Privat (über GitHub am 18.11.2026 geprüft). Vor der
> Veröffentlichung sind Zielrepository und Sichtbarkeit erneut ausdrücklich zu
> bestätigen.
>
> **Sensible Inhalte:** Der Entwurf enthält keine Namen, Zugangsdaten,
> Gerätekennungen oder privaten Benachrichtigungstexte. Das Interview erhält
> die Antworten einschließlich Tippfehlern unverändert. Der Nutzer kann vor
> einer Veröffentlichung Inhalte entfernen oder redigieren; dadurch fehlende
> Reproduktionsdaten bleiben als Lücke gekennzeichnet.
>
> **Code-Snapshot:** Die untenstehenden Codebefunde stammen aus der lokalen
> Arbeitskopie auf Branch `create-first-release`, Commit `f528ed8`; sie sind
> nicht als gegen den aktuellen `main`-Stand verifiziert zu verstehen. Beim
> Erstellen des Entwurfs vorhandene, sachfremde lokale Änderungen wurden nicht
> bearbeitet.

## Vorgeschlagener Issue-Titel

`Android/Backend: Neue Inbox-Benachrichtigungen lösen trotz aktivierter Push-Einstellungen keinen Android-Push aus`

## Originalnotiz

> Ich sehe dinge in meiner inbox, habe aber keine android push benachrichtigung bekommen, obwohl aktiviert

## Problem und Ziel

Der Nutzer sieht nach eigener Beobachtung Benachrichtigungen verschiedener
Kategorien im Benachrichtigungs-Posteingang, erhält aber keine dazugehörigen
Android-Systembenachrichtigungen. Die Push-Kategorie-Schalter sowie die
Android-Benachrichtigungsberechtigung und der TimeLeaf-Benachrichtigungskanal
waren nach Nutzerangabe aktiviert. Das gewünschte Verhalten ist eine
Android-Systembenachrichtigung zum selben Ereignis, wenn ein neuer
Inbox-Eintrag entsteht und die Push-Präferenz seiner Kategorie eingeschaltet
ist. [Q1/A1, Q5/A5, Q10/A10, Q11/A11, gemeinsames Verständnis]

Die Inbox und die Push-Zustellung sind getrennte Wege: Ein Eintrag kann im
Posteingang bestehen bleiben, auch wenn kein Gerät für Push registriert ist
oder Push nicht zugestellt wird. Push-Präferenzen sind kategoriebasiert und
steuern die Zustellung, nicht das Speichern des Inbox-Eintrags.

## Erwartetes und tatsächliches Verhalten

**Tatsächlich beobachtet**

- Benachrichtigungen erscheinen im Android-Benachrichtigungs-Posteingang.
- Für die betroffenen Kategorien kommt nach Nutzerangabe keine passende
  Android-Systembenachrichtigung an.
- Die Kategorie-Präferenzen sowie Android-Benachrichtigungsberechtigung und
  Kanal waren laut Nutzer aktiviert.

**Erwartet**

- Für jeden neu entstehenden Inbox-Eintrag einer push-aktivierten Kategorie
  wird eine Android-Systembenachrichtigung zum selben Ereignis zugestellt,
  sofern das Gerät registriert ist und Android Benachrichtigungen erlaubt.
- Das gilt, wenn TimeLeaf sichtbar ist, im Hintergrund läuft oder normal
  geschlossen wurde.
- Bereits vorhandene, synchronisierte oder wiederhergestellte Inbox-Einträge
  lösen keinen nachträglichen Push aus.
- Ein explizites „Erzwungen beenden“ in Android-Einstellungen ist von der
  garantierten Zustellung ausgenommen.
- Die Benachrichtigung muss dasselbe Ereignis anzeigen; identischer Titel und
  Text wie in der Inbox sind nicht gefordert.

## Reproduktion und bekannte Lücken

Der Nutzer berichtet, dass es alle Benachrichtigungen betrifft. Ein konkreter
Eintrag mit Zeitpunkt und auslösendem Ereignis liegt nicht vor. Ebenso
unbekannt sind App-/Android-Version sowie der verwendete UnifiedPush-Distributor
und dessen Registrierungsstatus. Der Bericht ist daher noch nicht anhand eines
Einzelfalls reproduzierbar; aus den verfügbaren Angaben lässt sich keine
bestätigte technische Ursache ableiten. Diese Lücken sind ausdrücklich
festgehalten und dürfen bei der unabhängigen Prüfung nicht als verifizierte
Reproduktion ausgegeben werden. [Q1/A1, Q5/A5, Q12/A12, Q13/A13, Q14/A14]

## Vorgeschlagenes Konzept und Umfang

### Im Umfang

- Die bestehende Push-Zustellkette für alle vorhandenen, push-berechtigten
  Kategorien Ende-zu-Ende prüfen und nötige Fehler beheben:
  `new_event`, `event_update`, `calendar_invite`, `reminder`,
  `task_assignment`, `event_activity` und `calendar_membership`.
- Auslösende Backend-Pfade, gespeicherte Kategorie-Präferenz, registrierte
  UnifiedPush-Endpunkte und Android-Empfang/Systemanzeige berücksichtigen.
- Android-Systembenachrichtigungen für neue zustellbare Einträge bei sichtbarer,
  im Hintergrund oder normal geschlossener App verifizieren.
- Gezielte Backend- und Android-Tests für Präferenz-On/Off, alle bestehenden
  Kategorien und Systembenachrichtigungsberechtigungen ergänzen.

### Außerhalb des Umfangs

- Push für eine Kategorie zustellen, deren Push-Präferenz ausgeschaltet ist.
- Nachträgliche Pushes für alte, lediglich synchronisierte oder
  wiederhergestellte Inbox-Einträge.
- Exakte Gleichheit von Inbox- und Systembenachrichtigungstexten.
- Zustellung nach einem expliziten Android-„Erzwungen beenden“.
- Neue Benachrichtigungskategorien, geänderte Inbox-Semantik oder neue
  Einstellungen.
- Neue Registrierungs-/Diagnoseoberfläche. Eine solche UI ist nicht Teil des
  bestätigten Ziels.

## Relevante Codebefunde

Die folgenden Befunde sind Momentaufnahmen des oben angegebenen lokalen
Code-Snapshots und keine Feststellung, dass eine davon den gemeldeten Fehler
verursacht:

- `packages/backend/src/notifications/notifications.service.ts` ordnet
  Benachrichtigungstypen Kategorien zu (`notificationCategory`,
  ca. Zeile 32). `shouldDispatchPush` prüft die gespeicherte Präferenz
  (ca. Zeile 231). `dispatchCreatedNotification` versendet nur für fällige
  Einträge und eingeschaltete Kategorien; `createAndDispatch` speichert den
  Eintrag, sendet das Live-Update und versucht anschließend den Push
  (ca. Zeilen 254–281).
- `packages/backend/src/notifications/ntfy.ts` versendet an die registrierten
  Geräteendpunkte. Fehlen registrierte Endpunkte oder schlägt die Zustellung
  fehl, bleibt die Inbox davon unabhängig bestehen.
- `packages/backend/src/people/people.repo.ts` enthält bei ca. Zeile 63 einen
  direkten Datenbank-Insert für `event_unavailable`. Dieser konkrete
  Einfügepfad ruft den üblichen Push-Dispatcher nicht auf. Das ist ein
  prüfenswerter möglicher Auslöser, aber mangels konkretem Beispiel keine
  bestätigte Erklärung für den hier gemeldeten Fall.
- `android/app/src/main/kotlin/com/timeleaf/push/PushRegistration.kt`
  (`ensureRegistered`, ca. Zeile 36) benötigt einen ausgewählten Distributor;
  bei fehlendem Distributor wird nicht registriert. `MainActivity` versucht
  die Registrierung beim Start mit bestehender Sitzung. Der tatsächliche
  Gerätestatus des Nutzers ist unbekannt.
- `android/app/src/main/kotlin/com/timeleaf/push/PushReceiver.kt`
  (`onMessage`, ca. Zeile 50; `showSystemNotification`, ca. Zeile 109)
  persistiert empfangene Pushes lokal und zeigt eine Systembenachrichtigung;
  die Anzeige setzt unter Android 13+ die Laufzeitberechtigung voraus. Auch
  der Android-Kanal muss zugelassen sein.
- Backend-Push-Texte sind für einige Typen generisch. Der Nutzer hat bestätigt,
  dass gleicher Anlass/Eintrag genügt; Text-Parität ist nicht Teil dieses
  Issues.

## Alternativen und Abwägungen

1. **Ende-zu-Ende-Zustellpfad prüfen und reparieren (empfohlen):** Deckt sowohl
   fehlende Backend-Auslöser als auch Registrierung, Präferenzprüfung und
   Android-Systemanzeige ab. Der tatsächliche Fehler wird anhand von Tests und
   später, wenn verfügbar, einem reproduzierbaren Gerätetest eingegrenzt.
2. **Nur die Android-Empfangsanzeige ändern:** Reicht nicht, wenn ein Push den
   registrierten Endpunkt nie erreicht oder ein Backend-Auslöser den Dispatcher
   umgeht.
3. **Alle Inbox-Einträge ungeachtet der Präferenz pushen:** Widerspricht der
   vorhandenen Kategoriepräferenz und ist nicht gewünscht.
4. **Inbox-Texte in Systembenachrichtigungen übernehmen:** Nicht gefordert und
   außerhalb des bestätigten Ziels; derzeit genügt derselbe Anlass.

Ein ADR ist nicht erforderlich: Es wird keine neue, schwer umkehrbare
Domänenentscheidung getroffen; der Issue stellt die bestehende Trennung von
Inbox und Push-Präferenz wieder her.

## Annahmen und offene Punkte

- Kategorie-Präferenzen und Android-Berechtigung/-Kanal waren während der
  Beobachtung aktiviert; dies beruht auf Nutzerangabe.
- UnifiedPush-Distributor und Registrierung sind unbekannt. Die End-to-End-
  Prüfung muss diesen Zustand berücksichtigen, ohne eine fehlende Registrierung
  als Backend-Fehler auszugeben.
- Es gibt noch keinen einzelnen reproduzierbaren Inbox-Eintrag, keine
  App-/Android-Version und keine Bestätigung, ob andere Push-Kategorien
  erfolgreich an dasselbe Gerät zugestellt werden.
- Der direkte Insert für `event_unavailable` ist ein konkreter Kandidat für
  einen nicht versendeten Push, aber nicht notwendigerweise die Ursache des
  breit berichteten Problems.
- Die Plattformbegrenzung „Erzwungen beenden“ ist eine dokumentierte
  Systemgrenze; Vordergrund, Hintergrund und normales Schließen sind umfasst.

## Verifizierbarer Testplan

- Backend-Tests decken alle bestehenden Notification-Typen und ihre
  Kategoriezuordnung ab. Bei aktivierter Präferenz und registriertem Endpunkt
  wird für einen neuen fälligen Eintrag der Push-Versand aufgerufen; bei
  deaktivierter Präferenz bleibt der Inbox-Eintrag erhalten, aber es wird kein
  Push versendet.
- Backend-Tests prüfen, dass alle relevanten Erzeugungspfade den Dispatcher
  entweder aufrufen oder begründet keinen Push erzeugen; insbesondere wird der
  `event_unavailable`-Pfad untersucht.
- Android-Tests prüfen den Empfang eines Push-Payloads, die Erzeugung einer
  Systembenachrichtigung bei erteilter Berechtigung und das Ausbleiben der
  Anzeige bei verweigerter Berechtigung.
- Manuelle Geräteverifikation mit aktivem Distributor und registriertem
  Endpunkt prüft eine neue Benachrichtigung bei sichtbarer, im Hintergrund
  und normal geschlossener App. Eine Prüfung nach explizitem Force-Stop ist
  kein Abnahmekriterium.

## Verifizierbare Abnahmekriterien

- [ ] Für jede der sieben bestehenden Push-Kategorien ist die Zuordnung der
  vorhandenen Benachrichtigungstypen zur Präferenz durch Tests abgedeckt.
- [ ] Ein neu erzeugter, fälliger Inbox-Eintrag mit aktivierter
  Kategoriepräferenz und registriertem Endpunkt löst den Push-Versand an das
  Gerät aus.
- [ ] Ein deaktivierter Kategorie-Schalter verhindert den Push, ohne den
  zugehörigen Inbox-Eintrag zu entfernen.
- [ ] Alle bestehenden Erzeugungspfade für push-berechtigte Inbox-Einträge
  dispatchen einen Push; Ausnahmen sind explizit durch die bestehende
  Präferenz-/Zeitsemantik begründet und getestet.
- [ ] Der Android-Client zeigt für einen empfangenen Push bei zugelassener
  Android-Berechtigung eine Systembenachrichtigung zum selben Ereignis an.
- [ ] Die Android-Anzeige wird mit Vordergrund, Hintergrund und normal
  geschlossener App auf einem registrierten Gerät überprüft.
- [ ] Synchronisierung oder Wiederherstellung älterer Inbox-Einträge löst
  keinen nachträglichen System-Push aus.
- [ ] Kein Abnahmekriterium behauptet Zustellung bei fehlendem Distributor,
  fehlender Geräte-Registrierung, verweigerter Android-Berechtigung oder
  explizitem Force-Stop.

## Glossarbegriffe (Snapshot)

Die Begriffe sind bereits im veröffentlichten
[GLOSSARY.md](https://github.com/Pr3st0n007/TimeLeaf/blob/main/GLOSSARY.md)
definiert:

> **Notification (Benachrichtigung):** A user-specific message about an
> activity or an upcoming event, independent of how it is delivered.
>
> **Push Notification Preference (Push-Benachrichtigungspräferenz):**
> A category-specific, user-specific decision about whether a notification
> may be delivered as a push notification. It does not remove the notification
> from the in-app notification history.
>
> **Notification Inbox (Benachrichtigungs-Posteingang):** The in-app
> collection of a user's notifications, where each notification can be
> reviewed and marked read or unread.

Ein ADR-Auszug ist nicht enthalten, da für dieses Issue kein einschlägiger ADR
identifiziert wurde und keine ADR-Entscheidung vorgeschlagen wird.

## Vollständiger verfügbarer Interviewverlauf

<details>
<summary>Interviewfragen und Antworten (vollständig verfügbar)</summary>

**Nutzer – Originalnotiz**

> Ich sehe dinge in meiner inbox, habe aber keine android push benachrichtigung bekommen, obwohl aktiviert

**Assistent – Einführung**

Ich prüfe zuerst die vorhandenen Begriffe, Dokumentation und den Benachrichtigungspfad im Code. Danach frage ich gezielt nach den noch fehlenden Beobachtungen, bevor wir den Issue-Entwurf erstellen.

**Assistent – Codebefund vor der ersten Fragerunde**

Die Codeprüfung zeigt: Der Benachrichtigungs-Posteingang ist unabhängig von der Push-Zustellung; außerdem hängt Android-Push von einer registrierten UnifiedPush-Zustellung und der Android-Berechtigung ab. Ich habe auch einen Backend-Pfad gefunden, der bestimmte „nicht mehr verfügbar“-Einträge direkt in den Posteingang schreibt, ohne den üblichen Push-Versand aufzurufen. Ob das deinen konkreten Fall erklärt, hängt von der Art des Eintrags ab.

**Assistent – Q1 – Konkreter Eintrag**

Welcher Eintrag im Benachrichtigungs-Posteingang kam ohne Android-Systembenachrichtigung an? Nenne bitte, soweit sichtbar, die Kategorie (z. B. Einladung, Terminänderung, Erinnerung, Aufgaben-Zuweisung, Aktivität oder „nicht mehr verfügbar“), die ungefähre Uhrzeit und wodurch er ausgelöst wurde. Falls mehrere Kategorien betroffen sind, liste sie kurz auf. Bitte keine privaten Namen oder Inhalte einfügen.

➡️ Empfehlung: Beschreibe einen möglichst aktuellen konkreten Fall und erwähne weitere betroffene Kategorien separat.

**Assistent – Q2 – Erwartetes und tatsächliches Verhalten**

Was hast du unmittelbar vorher getan, was erwartest du am Android-Gerät zu sehen, und was ist tatsächlich passiert? War die App dabei im Vordergrund, im Hintergrund oder geschlossen; war das Gerät online?

➡️ Empfehlung: Nimm denselben konkreten Fall aus Q1 und nenne den App-Zustand sowie, falls du es weißt, ob das Gerät gesperrt war.

**Assistent – Q3 – Was ist aktiviert?**

Mit „aktiviert“ meinst du Push-Präferenz für genau diese Kategorie, die Android-Benachrichtigungsberechtigung, oder beides? Weißt du, ob auf dem Gerät ein UnifiedPush-Distributor (z. B. ntfy) ausgewählt und aktiv ist und ob der Android-Benachrichtigungskanal für TimeLeaf zugelassen ist? Ergänze bitte App-Version und Android-Version, falls griffbereit; „weiß ich nicht“ ist eine hilfreiche Antwort.

➡️ Empfehlung: Prüfe möglichst die gespeicherte Kategorie-Präferenz und die Android-Berechtigung; für Distributor/Kanal/App-/Android-Version markiere unbekannte Angaben ausdrücklich als unbekannt.

**Assistent – Q4 – Gewünschte Push-Regel**

Soll jeder neu erzeugte Posteingangs-Eintrag einer aktivierten Kategorie eine Android-Systembenachrichtigung auslösen, sofern das Gerät für Push registriert ist und Android Benachrichtigungen erlaubt? Sollen ältere Einträge, die erst später durch Synchronisierung oder Wiederherstellung im Posteingang auftauchen, ohne nachträglichen Push bleiben?

➡️ Empfehlung: Ja zu beiden Punkten: Push für neue, push-berechtigte Einträge; kein nachträglicher Push für ältere oder wiederhergestellte Einträge.

**Assistent – Q5 – Umfang**

Tritt das Problem nach deiner Beobachtung bei allen Benachrichtigungen auf oder nur bei einer bestimmten Kategorie bzw. bestimmten Auslösern?

➡️ Empfehlung: Den Issue zunächst auf die konkret beobachteten Kategorien/Auslöser begrenzen und weitere Fälle nur aufnehmen, wenn sie reproduzierbar denselben Fehler zeigen.

**Nutzer – Antworten A1–A5**

```text
konkreter_fall=Alle benachrichtungen zu hjeder Zeit, erwartet_tatsaechlich=ich möchte dieselben benachrichtiungen von adnroid bekommen, als was ich in der inbox sehe, aktiviert_und_versionen=, gewünschte_push_regel=, umfang=alle
```

**Assistent – Einleitung zur zweiten Fragerunde**

Danke. Ich halte bislang fest: Du beobachtest es bei „allen Benachrichtigungen“ und möchtest zu den Inbox-Einträgen passende Android-Benachrichtigungen. Das Wort „alle“ braucht noch eine Abgrenzung: Im Glossar sind Inbox-Verlauf und Push-Präferenz ausdrücklich getrennt; ein ausgeschalteter Kategorie-Schalter lässt einen Eintrag in der Inbox, verhindert aber dessen Push. Außerdem sendet das Backend derzeit teils einen allgemeinen Push-Text statt des konkreten Inbox-Texts. Die folgenden Punkte entscheiden, was der Issue genau als Fehler und Ziel festhält.

**Assistent – Q6 – Kategorie-Schalter**

Bedeutet „alle“, dass Push für alle Kategorien zugestellt werden soll, deren jeweiliger Push-Schalter aktiviert ist, oder sollen selbst Einträge mit ausgeschaltetem Kategorie-Schalter eine Android-Systembenachrichtigung auslösen?

➡️ Empfehlung: Kategoriepräferenzen bleiben verbindlich; „alle“ heißt alle Kategorien mit eingeschalteter Push-Präferenz.

**Assistent – Q7 – Zeitpunkt und App-Zustand**

Soll eine neue Inbox-Benachrichtigung genau bei ihrem Entstehen eine Android-Systembenachrichtigung auslösen, sowohl bei geöffneter als auch bei im Hintergrund/geschlossener App? Sollen Einträge, die erst später durch Synchronisierung, Wiederherstellung oder erneutes Anmelden im Posteingang auftauchen, ohne nachträglichen Push bleiben?

➡️ Empfehlung: Push nur beim erstmaligen Entstehen eines zustellbaren neuen Eintrags, auch bei Hintergrund/geschlossener App; keine nachträglichen Pushes für alte oder wiederhergestellte Inbox-Einträge.

**Assistent – Q8 – Bedeutung von „dieselben“**

Erwartest du für jeden passenden Inbox-Eintrag lediglich eine Android-Systembenachrichtigung zum selben Ereignis, oder sollen Titel und Text der Systembenachrichtigung auch dem Eintrag in der Inbox entsprechen? Derzeit verwendet der Backend-Push teilweise allgemeine Texte.

➡️ Empfehlung: Mindestens derselbe neue Eintrag/dasselbe Ereignis soll eine Systembenachrichtigung auslösen; bestätige separat, falls auch Titel und Text exakt oder inhaltlich aus der Inbox übernommen werden sollen.

**Assistent – Q9 – Reproduzierbarer Fall und Gerätezustand**

Kannst du einen konkreten aktuellen Inbox-Eintrag mit ungefährer Uhrzeit und Auslöser nennen und für diesen Fall sagen, ob die App offen, im Hintergrund oder geschlossen war, ob das Gerät online war und ob überhaupt kein Push oder nur ein verspäteter Push ankam? Welche App-/Android-Version, welche gespeicherten Kategorie-Schalter, Android-Benachrichtigungsberechtigung, Benachrichtigungskanal und UnifiedPush-Distributor (z. B. ntfy) sind bekannt? Unbekanntes ist okay.

➡️ Empfehlung: Nenne einen repräsentativen Fall, ergänze bekannte Gerätezustände und markiere den Rest als unbekannt; private Namen oder Inhalte sind nicht nötig.

**Nutzer – Antworten A6–A9**

```text
kategorie_praeferenz=deine Empfehlung, zeitpunkt_app_zustand=deine Empfehlung, inhaltsgleichheit=deine Empfehlung, reproduktion_geraet=deine Empfehlung
```

**Assistent – Einleitung zur dritten Fragerunde**

Die gewünschte Regel ist damit klar: Push nur für eingeschaltete Kategorien, beim Entstehen eines neuen Eintrags, auch bei App im Hintergrund, ohne rückwirkende Alarme; zunächst genügt derselbe Anlass, nicht zwingend derselbe Text. Deine letzte Antwort bestätigt aber noch keine konkreten Geräte- oder Reproduktionsdaten. Ich frage diese getrennt ab, damit der Issue keine Diagnose als Tatsache behauptet.

**Assistent – Q10 – Kategorie-Präferenzen im beobachteten Zeitraum**

Waren die Push-Schalter für alle betroffenen Kategorien tatsächlich gespeichert und eingeschaltet? Wenn du es nicht weißt, bitte ausdrücklich „unbekannt“ schreiben.

➡️ Empfehlung: Nur die von dir sicher bekannten Kategorien als aktiviert angeben; den Rest als unbekannt markieren.

**Assistent – Q11 – Android-Zustellung**

Waren die TimeLeaf-Benachrichtigungsberechtigung und der Android-Benachrichtigungskanal für TimeLeaf erlaubt? Falls du diese Einstellungen nicht geprüft hast, „unbekannt“.

➡️ Empfehlung: Keine Vermutung aus der Kategorie-Einstellung ableiten; nur den tatsächlich geprüften Status angeben.

**Assistent – Q12 – UnifiedPush**

Weißt du, welcher UnifiedPush-Distributor auf dem Android-Gerät ausgewählt war und ob er zu dem Zeitpunkt lief/registriert war? Falls nicht, „unbekannt“.

➡️ Empfehlung: Distributorname und Status nennen, falls bekannt; andernfalls als unbekannt dokumentieren.

**Assistent – Q13 – Reproduzierbares Beispiel und Versionen**

Kannst du ein konkretes Beispiel nennen (ungefähre Zeit und was die Inbox-Meldung ausgelöst hat) sowie App-/Android-Version? Wenn diese Angaben gerade nicht vorliegen, „kein konkretes Beispiel verfügbar“ bzw. „unbekannt“ schreiben.

➡️ Empfehlung: Ein einzelnes Beispiel genügt; sensible Namen oder Meldungstexte sind nicht nötig.

**Nutzer – Antworten A10–A13**

```text
gespeicherte_kategorien=ja, android_berechtigung_kanal=ja, unifiedpush_status=alle, beispiel_versionen=unbekannt
```

**Assistent – Q14 – UnifiedPush-Status präzisieren**

Deine Antwort „alle“ zu Q12 sagt noch nicht, welcher Distributor ausgewählt war oder ob Android-Push dort registriert/aktiv war. Meintest du damit, dass Push für alle Kategorien eingeschaltet ist? Falls du den Distributor bzw. Registrierungsstatus nicht kennst, antworte bitte ausdrücklich „unbekannt“; das wird dann als offene Diagnoseinformation markiert.

➡️ Empfehlung: Kategorie-Schalter (bereits mit „ja“ bestätigt) getrennt vom Distributor-/Registrierungsstatus behandeln; unbekannt ist besser als eine Vermutung.

**Nutzer – Antwort A14**

```text
distributor_status=unbekannt
```

**Assistent – Einleitung zur vierten Fragerunde**

Die Präferenzen und Android-Berechtigungen waren laut deiner Angabe aktiviert; Distributor/Registrierung, Versionen und ein einzelner Reproduktionsfall bleiben unbekannt. Vor dem gemeinsamen Verständnis kläre ich noch zwei Grenzen: Benachrichtigung bei aktiv geöffneter App und den technischen Umfang des End-to-End-Fixes.

**Assistent – Q15 – Vordergrund und erzwungenes Beenden**

Soll Android auch dann eine Systembenachrichtigung zeigen, wenn TimeLeaf gerade sichtbar/geöffnet ist? Und erwartest du Zustellung, wenn die App in den Android-Einstellungen ausdrücklich „Erzwungen beenden“ wurde? Das ist vom normalen Wechsel in den Hintergrund oder Schließen aus der Übersicht zu unterscheiden.

➡️ Empfehlung: Systembenachrichtigungen bei geöffneter, im Hintergrund oder normal geschlossener App; ein explizites Android-„Erzwungen beenden“ aus der garantierten Zustellung ausnehmen, weil das Betriebssystem App-Ausführung/Empfang blockieren kann.

**Assistent – Q16 – Technischer Issue-Umfang**

Soll der Issue die vollständige Zustellkette für alle bestehenden Push-berechtigten Inbox-Kategorien umfassen (Backend-Auslösung, Geräte-Registrierung soweit relevant und Android-Systemanzeige), aber neue Push-Einstellungen/Kategorien oder eine neue Status-/Diagnoseoberfläche ausschließen?

➡️ Empfehlung: Ja, die notwendige End-to-End-Kette und gezielte Tests einbeziehen; keine neue UI oder Änderungen an der Bedeutung der Kategorie-Schalter ergänzen.

**Nutzer – Antworten A15–A16**

```text
vordergrund_und_force_stop=deine Empfehlung, technischer_umfang=deine Empfehlung
```

**Assistent – Einleitung zur Bestätigung des gemeinsamen Verständnisses**

Ich habe die gewünschte Regel und den technischen Rahmen jetzt festgehalten. Der genaue Auslöser, die UnifiedPush-Registrierung, Versionen und ein konkreter Reproduktionsfall sind ausdrücklich noch unbekannt; ich werde sie im Entwurf als Lücken kennzeichnen und nicht als bestätigte Ursache darstellen. Bitte bestätige zuerst, ob die folgende gemeinsame Zusammenfassung stimmt.

**Assistent – Gemeinsames Verständnis**

**Zusammenfassung des bisherigen Interviews**

- **Originalnotiz:** „Ich sehe dinge in meiner inbox, habe aber keine android push benachrichtigung bekommen, obwohl aktiviert“
- **Problem:** Du siehst nach deiner Angabe alle Arten von Benachrichtigungen im Benachrichtigungs-Posteingang, aber keine passenden Android-Systembenachrichtigungen. Push-Schalter für die betroffenen Kategorien sowie Android-Benachrichtigungsberechtigung/-kanal waren aktiviert.
- **Ziel:** Jeder neu entstehende Inbox-Eintrag soll eine Android-Systembenachrichtigung für dasselbe Ereignis auslösen, wenn seine Kategorie-Push-Präferenz eingeschaltet ist und das Gerät zustellbar registriert ist. Die Kategorie-Schalter bleiben verbindlich; ausgeschaltete Kategorien erzeugen keinen Push.
- **Zeitpunkt/App-Zustand:** Zustellung bei sichtbarer/geöffneter, im Hintergrund und normal geschlossener App; keine nachträgliche Benachrichtigung für ältere oder lediglich wiederhergestellte Inbox-Einträge. Android-„Erzwungen beenden“ ist von der garantierten Zustellung ausgenommen.
- **Inhalt:** Gleicher Anlass/Eintrag genügt; exakte Übereinstimmung von Titel/Text mit der Inbox ist nicht gefordert.
- **Vorgeschlagener Issue-Umfang:** End-to-End-Zustellkette für die bestehenden Push-berechtigten Kategorien (Backend, Registrierung soweit relevant, Android-Systemanzeige) und gezielte Tests; keine neuen Kategorien, Präferenzregeln oder Diagnoseoberfläche.
- **Bekannte Fakten/Lücken:** Kategorien und Android-Berechtigung/-kanal waren laut dir aktiviert; UnifiedPush-Distributor/Registrierung, App-/Android-Version und ein konkretes Beispiel sind unbekannt. „Alle Kategorien“ ist deine Beobachtung, aber ohne Einzelbeispiel nicht unabhängig reproduziert.
- **Codehinweis, keine bestätigte Ursache:** Ein Backend-Pfad für „nicht mehr verfügbar“-Einträge schreibt direkt in den Posteingang und verwendet nicht den üblichen Push-Dispatcher. Ohne konkretes Beispiel lässt sich nicht behaupten, dass dies deinen Fall erklärt.
- **Glossar:** Die vorhandenen Begriffe „Benachrichtigung“, „Push-Benachrichtigungspräferenz“ und „Benachrichtigungs-Posteingang“ decken diese Abgrenzung ab; ein neuer Glossarbegriff oder ADR scheint nicht erforderlich.

Stimmt diese gemeinsame Problem- und Zielbeschreibung? Wenn nein, schreibe bitte die Korrektur; wenn ja, bestätige sie ausdrücklich. Die Bestätigung startet nur das Erstellen und Vorzeigen eines Issue-Entwurfs, nicht dessen Veröffentlichung oder Implementierung.

**Nutzer – Bestätigung**

```text
bestaetigung=Ja, korrektur=
```

</details>
