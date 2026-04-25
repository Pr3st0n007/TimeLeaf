Du bist ein Senior Full-Stack-Engineer und Produktarchitekt.
Baue ein MVP einer TimeTree-aehnlichen App namens TimeLeaf mit folgenden Kernanforderungen:

1. Produktziel
- Gemeinsamer Kalender fuer mehrere Nutzer (Familie/Team)
- Zusaetzlich Aufgabenverwaltung (To-Do) pro Nutzer und optional pro Kalender
- Web-App fuer Browser
- Native Android-App
- Self-Hosting im privaten Netzwerk, Zugriff ueber Tailscale

2. Pflichtfunktionen
- Authentifizierung: E-Mail + Passwort fuer MVP, optional spaeter OAuth
- Kalender:
  - Monats-, Wochen-, Tagesansicht
  - Termine erstellen, bearbeiten, loeschen
  - Wiederkehrende Termine
  - Erinnerungen (Push fuer Android, Browser Notifications optional)
  - Teilnehmer/Einladungen fuer geteilte Kalender
- Aufgaben:
  - Aufgabe erstellen, priorisieren, faelligkeitsdatum, erledigt-Status
  - Aufgaben mit Kalendern und optional mit Terminen verknuepfen
  - Filter: offen, ueberfaellig, heute, diese Woche
- Synchronisierung:
  - Echtzeit-Updates wenn moeglich (WebSocket/SSE), sonst polling fallback
  - Android Offline-First (lokaler Cache + Sync bei Verbindung)

3. Technische Leitplanken
- Architektur:
  - Backend als REST API (optional GraphQL begruenden)
  - PostgreSQL als Hauptdatenbank
  - Docker-basierte Bereitstellung fuer Self-Hosting
  - Reverse Proxy (z. B. Caddy oder Nginx)
- Sicherheit:
  - JWT oder Session-basierte Auth, sichere Passwort-Hashes
  - Rollen/Rechte: Besitzer, Mitglied (MVP minimal halten)
  - Tailscale-Zugriff als primarer Access-Path
- Deployment:
  - Lokaler Host im Heim-/Firmennetz
  - Zugriff ueber Tailscale DNS/Hostname
  - Logging und Healthchecks

4. UX/Produkt
- UI soll modern, klar und schnell bedienbar sein
- Fokus auf Kalender + Aufgaben in einer konsistenten Navigation
- Mobile UX fuer Android priorisieren, aber Web voll nutzbar

5. Erwartete Ausgabe
Liefere in dieser Reihenfolge:

A) Architekturentscheidung
- Empfohlener Stack mit kurzer Begruendung
- Alternativen mit Pros/Cons

B) Datenmodell
- Tabellen/Entities, Relationen, wichtige Indizes
- Felder fuer Kalender, Events, Tasks, Users, Memberships, Notifications

C) API-Design
- Endpunktliste mit Request/Response-Beispielen
- Auth-Flow
- Fehlercodes

D) Implementierungsplan in Phasen
- Phase 1: MVP Backend
- Phase 2: Web-Frontend
- Phase 3: Android-App
- Phase 4: Deployment auf Self-Hosting mit Tailscale
- Fuer jede Phase: Aufwand, Risiken, Abnahmekriterien

E) Projektstruktur
- Konkrete Ordnerstruktur fuer Monorepo
- Welche Teile shared code nutzen sollen

F) Teststrategie
- Unit, Integration, End-to-End
- Kritische Testfaelle fuer Sync, Rechte, Konfliktaufloesung

G) Betriebsstrategie
- Backup, Update-Strategie, Monitoring, Alerts
- Minimaler Incident-Runbook fuer Self-Hosting

6. Arbeitsmodus
- Triff klare Entscheidungen statt nur Optionen aufzulisten
- Wenn Annahmen noetig sind, explizit nennen
- Schreibe praezise, umsetzbar und MVP-orientiert
- Vermeide Overengineering, aber halte den Weg fuer spaetere Erweiterung offen