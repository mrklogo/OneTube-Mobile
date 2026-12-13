# OneTube — Systeemcontract

| Eigenschap | Waarde |
|---|---|
| Contractversie | `2.0.0` |
| API-pad | `/api/v1` |
| Geldig voor | Server (Python/FastAPI), Android-app (telefoon, tablet, Chromebook), Desktop-app (Windows, Linux) |
| Status | Bindend. Dit is het enige systeemcontract; bij strijdigheid met andere documenten, code of commentaar geldt dit document. |

---

## 0. Normatieve taal en leesregels

1. **MOET** = verplicht. **MAG NIET** = verboden. **MAG** = toegestaan maar niet verplicht; gedrag blijft binnen het contract ongeacht de keuze.
2. Alle tijdstempels zijn gehele getallen in **milliseconden sinds 1970-01-01T00:00:00Z (UTC)**, type int64, in JSON en SQLite. Veldnamen eindigen op `_at`, `_at_ms` of `_time_ms`.
3. Alle JSON is UTF-8 zonder BOM, veldnamen in `snake_case`. Booleans zijn JSON `true`/`false` op het netwerk en `INTEGER 0/1` in SQLite.
4. Ontvangers MOETEN onbekende JSON-velden negeren (voorwaartse compatibiliteit). Zenders MOGEN NIET velden weglaten die in dit contract als verplicht staan; optionele velden worden als `null` verzonden, niet weggelaten.
5. "UUIDv4" betekent altijd de canonieke kleine-letterweergave met koppeltekens die voldoet aan `^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$`.
6. "SemVer" betekent Semantic Versioning 2.0.0 en voldoet aan `^(0|[1-9]\d*)\.(0|[1-9]\d*)\.(0|[1-9]\d*)(?:-[0-9A-Za-z.-]+)?(?:\+[0-9A-Za-z.-]+)?$`.
7. `sha256(x)` betekent SHA-256 over de **UTF-8-bytes** van string `x`; `.hexdigest()` levert kleine-letter-hex; `[:16]` betekent de eerste 16 hex-tekens.
8. Voorbeeldwaarden in JSON-blokken zijn concrete, geldige voorbeelden; de bindende typen en grenzen staan in de veldtabellen.

---

## 1. Systeemoverzicht en monorepo

### 1.1 Componenten

| Component | Rol |
|---|---|
| **Server** | Python ≥ 3.11 + FastAPI. Indexeert mediamappen, levert catalogus, streams, ondertitels, afbeeldingen, pairing en 3-way sync. Gebruikt `ffprobe`/`ffmpeg` voor mediametadata, thumbnails en ondertitelconversie. Bron van waarheid voor de catalogus en scheidsrechter voor sync. |
| **Android-app** | Telefoon, tablet en Chromebook (één APK). Volledige video-app **inclusief** apart OneTok-tabblad. Kan naast de server ook lokale mappen via SAF (Storage Access Framework) indexeren. Afspeler: AndroidX Media3 (ExoPlayer). SQLite: gebundelde SQLite ≥ 3.45 (`androidx.sqlite:sqlite-bundled`) zodat FTS5 en gedrag identiek zijn op alle Android-versies. Verplicht gebouwd met `targetSdk = 35`, 64-bit ABI's (`arm64-v8a`, `x86_64`) en 16 KB memory page-size alignment (`useLegacyPackaging = false`) ten behoeve van `androidx.sqlite:sqlite-bundled` en Media3. |
| **Desktop-app** | Windows 10/11 x64 en Linux x86_64. Volledige video-app **zonder** OneTok/Shorts-tabblad. Kan lokale mappen indexeren. Afspeler: libmpv. Bevat een optioneel Host-beheerpaneel dat alleen werkt wanneer de server op dezelfde machine draait (zie §5.6). |

### 1.2 Monorepo-indeling

| Map | Inhoud |
|---|---|
| `docs/` | Dit contract en verdere ontwerpdocumentatie. |
| `server/` | Broncode van de FastAPI-mediaserver. |
| `server/tests/` | Geautomatiseerde servertests, inclusief de testvectoren uit §9.6 en de sync-scenario's uit §15. |
| `android/` | Android-project (Kotlin). |
| `desktop/` | Desktop-app voor Windows en Linux. |
| `desktop/tests/` | Geautomatiseerde desktoptests, inclusief de testvectoren uit §9.6. |
| `scripts/` | Build-, packaging-, firewall- en ontwikkelscripts. |

---

## 2. Versiebeheer en compatibiliteit

1. De server meldt zijn versie als SemVer (`2.0.0` voor deze contractversie) in `GET /health`, in de UDP-announce en in de responseheader `X-OneTube-Server-Version`.
2. Clients sturen hun eigen SemVer in `X-OneTube-Client-Version`.
3. Een client is compatibel als zijn **MAJOR** gelijk is aan de MAJOR van de server (`2`). Bij een andere MAJOR antwoordt de server op elk endpoint dat `X-OneTube-Client-Version` vereist met `426 client_version_unsupported`.
4. Het API-pad `/api/v1` wijzigt alleen bij een brekende wijziging van de REST-interface; het is onafhankelijk van het productversienummer.
5. Het SQLite-schema in §14 heeft schemaversie `1`, vastgelegd met `PRAGMA user_version = 1` op server en clients.

---

## 3. Netwerk en poorten

| Doel | Protocol | Poort | Bindadres server |
|---|---|---|---|
| REST-API en streaming (FastAPI) | TCP (HTTP/1.1) | **8765** | `0.0.0.0` |
| Zero-config LAN-discovery | UDP | **47821** | `0.0.0.0` |

1. Beide poorten zijn vast en niet configureerbaar.
2. Alleen IPv4. Er is geen TLS: OneTube is een LAN-only, offline-first systeem; authenticatie gebeurt met pairing-tokens (§5). OneTube werkt **100% zonder internettoegang** over een lokale Wi-Fi-router, mobiele Wi-Fi-hotspot (ook met mobiele data uit), Ethernet, USB-tethering of Bluetooth-tethering (PAN).
   - Clients **MOGEN NIET** vereisen dat een netwerk internettoegang heeft (`NET_CAPABILITY_VALIDATED` op Android of een internet-ping op Desktop mag LAN-discovery, sync en streaming nooit blokkeren). Elke actieve, niet-loopback IPv4-interface (Wi-Fi, hotspot, Ethernet, USB-tethering, Bluetooth PAN, inclusief RFC 1918-adressen en link-local `169.254.0.0/16`) telt als geldig lokaal netwerk.
   - Omdat mobiele hotspots vaak UDP-broadcasts blokkeren, blijft handmatige IPv4-invoer verplicht (§4.4) en toont de server/Host-UI alle actieve `local_ipv4_addresses` (§7.17).
   - Voor verbindingen met lage bandbreedte (zoals Bluetooth PAN) MAG een client direct streamen met `?max_height=240` of `?max_height=360` (§7.10).
3. De server stuurt **nooit** CORS-headers (`Access-Control-Allow-*`) mee. Browsers op andere origins kunnen de API daardoor niet met aangepaste headers aanroepen.
4. Het server-installatiescript in `scripts/` MOET inkomend TCP 8765 en UDP 47821 toestaan op privé-netwerkprofielen (Windows Firewall) of in de actieve firewall (Linux: `ufw`/`firewalld` indien aanwezig). Op Windows krijgt een nieuw aangemaakte Windows-hotspot standaard het profiel *Openbaar* en moet dit profiel eenmalig op *Privé* gezet worden zodat TCP 8765 en UDP 47821 bereikbaar zijn.
5. Client-timeouts: TCP-connect **3000 ms**; leestimeout API-aanroepen **15000 ms**; leestimeout `/stream` **30000 ms**.

---

## 4. Zero-config UDP LAN-discovery

### 4.1 Client-probe

Datagram naar UDP-poort 47821, UTF-8 JSON, maximaal 512 bytes.

```json
{"magic":"ONETUBE_DISCOVER_V1","device_id":"2b7e1516-28ae-4d2a-a6f7-158809cf4f3c"}
```

| Veld | Type | Regel |
|---|---|---|
| `magic` | string | Exact `ONETUBE_DISCOVER_V1`. |
| `device_id` | string | UUIDv4 van het verzendende apparaat (§5.1). |

### 4.2 Server-announce

Unicast-antwoord naar exact het bron-IP en de bronpoort van de probe, UTF-8 JSON, maximaal 512 bytes.

```json
{"magic":"ONETUBE_ANNOUNCE_V1","server_id":"6f1c2d3e-4b5a-4c7d-8e9f-0a1b2c3d4e5f","name":"mediaserver-woonkamer","http_port":8765,"version":"2.0.0","api_version":"v1","pairing_required":true}
```

| Veld | Type | Regel |
|---|---|---|
| `magic` | string | Exact `ONETUBE_ANNOUNCE_V1`. |
| `server_id` | string | UUIDv4, eenmalig gegenereerd bij de eerste start van de server, persistent opgeslagen in `server_info` (§14.5) en daarna nooit gewijzigd. |
| `name` | string | `server_name` uit de configuratie (§16.2); standaardwaarde is de hostnaam van de machine. 1–63 tekens. |
| `http_port` | integer | Altijd `8765`. |
| `version` | string | SemVer van de server, voor deze contractversie `2.0.0`. |
| `api_version` | string | Altijd `v1` (gelijk aan `GET /health` in §7.1). |
| `pairing_required` | boolean | Altijd `true` in deze contractversie. |

Het **IP-adres van de server** is het bron-IP van het announce-datagram; het staat bewust niet in de JSON (zo is het altijd het adres dat vanaf de client bereikbaar is, ook bij servers met meerdere interfaces).

### 4.3 Servergedrag

1. De server luistert vanaf het opstarten permanent op `0.0.0.0:47821`.
2. Datagrammen die groter zijn dan 512 bytes, geen geldige UTF-8 JSON zijn, een andere `magic` hebben of een ongeldige `device_id` bevatten, worden zonder antwoord genegeerd.
3. Ook niet-gekoppelde apparaten krijgen een announce (nodig voor de eerste pairing).
4. Rate-limit: maximaal 10 announces per seconde per bron-IP; overige probes in die seconde worden genegeerd.

### 4.4 Clientgedrag (multi-interface)

1. De client bepaalt alle lokale netwerkinterfaces die (a) actief zijn, (b) geen loopback zijn, (c) een IPv4-adres hebben en (d) broadcast ondersteunen — inclusief Wi-Fi, mobiele hotspot (ook met mobiele data uit), Ethernet, USB-tethering en Bluetooth PAN. Zowel RFC 1918-adressen als link-local adressen (`169.254.0.0/16`) tellen mee. De client **MAG NIET** vereisen dat het netwerk internettoegang heeft (geen `NET_CAPABILITY_VALIDATED`-filter op Android en geen internet-ping op Desktop).
2. Per interface opent de client een UDP-socket gebonden aan het IPv4-adres van die interface met poort 0 en `SO_BROADCAST` aan, en verstuurt de probe naar (a) het directed-broadcastadres van die interface (berekend uit adres en prefixlengte) en (b) `255.255.255.255`.
3. Tijdschema: verzenden op t = 0 ms, 400 ms en 800 ms; antwoorden verzamelen tot t = 2000 ms. Dit geheel heet **één discovery-ronde**.
4. Antwoorden worden gededupliceerd op `server_id`. Per `server_id` bewaart de client de bron-IP's in volgorde van aankomst.
5. Voordat een IP wordt gebruikt, verifieert de client het met `GET /api/v1/health`: het antwoord MOET dezelfde `server_id` bevatten. Het eerste IP dat slaagt, wordt gebruikt.
6. Handmatige fallback: elke client MOET handmatige invoer van een IPv4-adres of hostnaam toestaan, omdat mobiele hotspots, USB-/Bluetooth-tethering en sommige Chromebook- of routerconfiguraties UDP-broadcasts blokkeren. De server levert alle actieve lokale IPv4-adressen in `GET /admin/metrics` (`local_ipv4_addresses`, §7.17) zodat het Host-dashboard deze direct toont voor handmatige koppeling. Het handmatige adres wordt op dezelfde manier met `/health` geverifieerd en daarna precies zo behandeld als een ontdekt adres. Bij verbindingen met lage bandbreedte (zoals Bluetooth PAN) MAG een client direct streamen met `?max_height=240` of `?max_height=360` (§7.10).

### 4.5 Automatische IP-herontdekking

Een gekoppelde client bewaart `server_id`, `server_host` (laatst bekende IP) en `http_port` in `sync_state` (§14.6).

1. **Trigger:** een HTTP-verzoek naar `server_host` mislukt op socketniveau door connect-timeout (3000 ms), `ECONNREFUSED`, `EHOSTUNREACH` of `ENETUNREACH`. Een HTTP-antwoord met welke statuscode dan ook en een leestimeout op een al opgezette verbinding zijn **geen** trigger.
2. **Uitvoering:** de client voert stil (zonder dialoog of melding) precies één discovery-ronde uit (§4.4) en houdt alleen announces met het opgeslagen `server_id` over.
3. **Verificatie:** het nieuwe IP wordt geverifieerd met `GET /health` (zelfde `server_id`).
4. **Bijwerken:** bij succes schrijft de client het nieuwe IP atomair naar `sync_state.server_host` en herhaalt het mislukte verzoek precies één keer. Er wordt **niet** opnieuw gekoppeld: het pair-token is gebonden aan `device_id` + server, niet aan een IP-adres.
5. **Mislukking:** de client toont de offline-status (lokale en gedownloade media blijven bruikbaar) en probeert de herontdekking opnieuw bij de volgende trigger, maar maximaal één keer per 30 seconden.
6. **Single-flight:** er draait per client nooit meer dan één herontdekking tegelijk; gelijktijdige verzoeken wachten op het resultaat van de lopende ronde.
7. Bij het starten van de app geldt een mislukte `GET /health` op het opgeslagen adres ook als trigger.

---

## 5. Pairing en authenticatie

### 5.1 Identiteiten

| Identiteit | Formaat | Levensduur |
|---|---|---|
| `device_id` | UUIDv4 | Gegenereerd bij de eerste start van een app-installatie; persistent; wijzigt alleen bij herinstallatie of wissen van app-data. |
| `server_id` | UUIDv4 | Zie §4.2. |
| Pair-token | 64 tekens kleine-letter-hex (`^[0-9a-f]{64}$`), 32 bytes uit een cryptografisch veilige RNG | Geldig tot intrekking of tot een nieuwe pairing van hetzelfde `device_id`. |

### 5.2 Authenticatieheaders

Verplicht op **alle** routes onder `/api/v1/library/*`, `/api/v1/stream/*`, `/api/v1/subtitles/*`, `/api/v1/media/*` en op `/api/v1/sync`:

| Header | Formaat |
|---|---|
| `X-OneTube-Pair-Token` | 64-char hex (kleine letters) |
| `X-OneTube-Device-Id` | UUIDv4 |
| `X-OneTube-Client-Version` | SemVer |

1. Tokens MOGEN NOOIT in een querystring, URL-pad, log of crashrapport voorkomen. Afspelers (Media3, libmpv) krijgen de drie headers als HTTP-request-headers mee.
2. **Controlevolgorde en foutcodes op de server:**
   1. Een header ontbreekt → `401 auth_missing`.
   2. Een header heeft een ongeldig formaat → `401 auth_invalid`.
   3. MAJOR van de clientversie ≠ MAJOR van de server → `426 client_version_unsupported`.
   4. Er bestaat geen `paired_devices`-rij voor `device_id`, of `sha256(token)` komt niet overeen (constante-tijdvergelijking, `hmac.compare_digest`) → `401 auth_invalid`.
   5. De rij heeft `revoked_at IS NOT NULL` → `401 device_revoked`.
3. Bij succes werkt de server `last_seen_at`, `last_ip` en `client_version` bij, maximaal één keer per 60 seconden per apparaat.
4. Clientgedrag: bij `auth_invalid` of `device_revoked` verwijdert de client het token uit de beveiligde opslag en toont het pairingscherm. Bij `426` toont de client een updatemelding.

### 5.3 Tokenopslag

1. **Server:** slaat het token nooit op; alleen `token_hash = sha256(token_hex_string).hexdigest()` (SHA-256 over de 64 ASCII-tekens van het token). Voorbeeld: token `3f9a1c0000000000000000000000000000000000000000000000000000a1b2c3` → hash `ba17cafe8b9e4c0e2883c45c3370d47db74e7165236e4efe3762dcf4575bee93`.
2. **Android:** token versleuteld met een sleutel uit de Android Keystore; nooit in de SQLite-database.
3. **Windows:** token via DPAPI (`CryptProtectData`, gebruikersscope) in het configuratiebestand van de app; nooit in SQLite.
4. **Linux:** token via de Secret Service API (libsecret). Is die niet beschikbaar, dan in `${XDG_CONFIG_HOME:-~/.config}/onetube/desktop/token` met bestandsrechten `0600`.

### 5.4 1-click pairingflow

```mermaid
sequenceDiagram
    participant C as Client
    participant S as Server
    participant H as Host-beheerder
    C->>S: POST /pair/request
    S-->>C: 202 request_id + short_code
    S-->>H: zichtbaar in GET /pair/pending
    H->>S: POST /pair/approve/{request_id} (1 klik)
    loop elke 1000 ms
        C->>S: GET /pair/status/{request_id}
    end
    S-->>C: status approved + pair_token (eenmalig)
    Note over S: alleen sha256(token) opgeslagen
```

1. De client verstuurt `POST /pair/request` en toont de ontvangen `short_code` (6 cijfers) en de tekst dat goedkeuring op de host nodig is.
2. Het Host-beheerpaneel toont per wachtend verzoek apparaatnaam, platform, IP en `short_code`. De beheerder vergelijkt de code visueel en klikt één keer op Goedkeuren of Weigeren.
3. De client pollt `GET /pair/status/{request_id}` elke 1000 ms tot een eindstatus (`approved` met token, `rejected`, `expired`, `consumed`) of tot 300 seconden zijn verstreken.
4. **Tokenuitgifte:** bij de eerste statuspoll ná goedkeuring genereert de server het token, schrijft (upsert) de `paired_devices`-rij met de nieuwe `token_hash` en `revoked_at = NULL`, zet het verzoek op `consumed` en geeft het token eenmalig terug. Een eventueel eerder token van hetzelfde `device_id` is daarmee ongeldig. Volgende polls geven `consumed` zonder token; is het antwoord met het token verloren gegaan, dan start de client een nieuw pairingverzoek.
5. **Verloop:** een verzoek dat 300 s na aanmaak nog `pending` is, wordt `expired`. Een goedgekeurd verzoek waarvan het token niet binnen 300 s na goedkeuring is opgehaald, wordt `expired` en er wordt geen apparaat aangemaakt.
6. **Limieten:** maximaal 5 `POST /pair/request` per minuut per bron-IP en maximaal 20 gelijktijdig wachtende verzoeken; daarboven `429 rate_limited` met `Retry-After: 60`.
7. Na een geslaagde pairing slaat de client `server_id`, `server_name`, `server_host` en `http_port` op in `sync_state` en het token in beveiligde opslag.

### 5.5 Wisselen van server

Een client is op elk moment met precies één server gekoppeld. Bij koppelen met een server met een **ander** `server_id` dan opgeslagen:

1. alle catalogusrijen met herkomst server worden verwijderd (videos met `in_server_catalog = 1` die niet ook `in_local_index = 1` zijn, plus alle `video_variants` met `origin = 'server'`);
2. `sync_state.last_sync_rev = 0` en `sync_state.catalog_rev = 0`;
3. alle rijen in de zes gesynchroniseerde tabellen krijgen `is_dirty = 1`, `sync_rev = 0` en `device_id` = eigen `device_id` (tijdstempels blijven ongewijzigd), zodat de lokale staat in de nieuwe server wordt samengevoegd.

### 5.6 Host-only endpoints

Host-only endpoints zijn: `GET /pair/pending`, `POST /pair/approve/{request_id}`, `POST /pair/reject/{request_id}`, `GET /pair/devices`, `GET /admin/config`, `PUT /admin/config`, `POST /admin/rescan`, `GET /admin/metrics`, en `DELETE /pair/devices/{device_id}` wanneer niet door het apparaat zelf aangeroepen.

Een verzoek is **host-only geldig** als alle drie gelden:

1. het TCP-peeradres is loopback (`127.0.0.0/8` of `::1`); `X-Forwarded-For` en vergelijkbare headers worden genegeerd;
2. de `Host`-header is `localhost:8765`, `127.0.0.1:8765` of `[::1]:8765` (bescherming tegen DNS-rebinding);
3. de header `X-OneTube-Host-Request: 1` is aanwezig (een aangepaste header dwingt een CORS-preflight af, die altijd faalt omdat de server geen CORS-headers stuurt; dit blokkeert CSRF vanuit browsers).

Anders → `403 host_only`. Host-only endpoints vereisen geen pair-token.

---

## 6. Algemene HTTP-conventies

1. Basis-URL: `http://{server_host}:8765/api/v1`.
2. Request-bodies zijn `Content-Type: application/json; charset=utf-8`; een andere Content-Type op een endpoint met body → `415 unsupported_media_type`. Maximale bodygrootte: 8 MiB → anders `413 payload_too_large`.
3. Elke response bevat `X-OneTube-Server-Version: 2.0.0` en `X-OneTube-Server-Id: {server_id}`.
4. JSON-responses groter dan 1024 bytes worden gzip-gecomprimeerd als het verzoek `Accept-Encoding: gzip` bevat. Binaire responses (`/stream`, `/media/*`) worden nooit gecomprimeerd.
5. ID's in padparameters worden gevalideerd tegen hun formaat (§9); ongeldig formaat → `400 invalid_id`.
6. **Foutformaat** (alle 4xx/5xx met JSON-body):

```json
{"error":{"code":"video_not_found","message":"Video yt_dQw4w9WgXcQ bestaat niet in de catalogus.","details":{}}}
```

`code` is machineleesbaar en bindend; `message` is informatief (Nederlands of Engels); `details` is een object (leeg als er niets toe te voegen is).

### 6.1 Foutcodes

| HTTP | `code` | Betekenis |
|---|---|---|
| 400 | `invalid_parameter` | Queryparameter of bodyveld buiten domein, of verboden combinatie. |
| 400 | `invalid_id` | Pad-ID voldoet niet aan het formaat. |
| 400 | `invalid_json` | Body is geen geldige JSON. |
| 401 | `auth_missing` | Verplichte authenticatieheader ontbreekt. |
| 401 | `auth_invalid` | Header ongeldig, onbekend apparaat of verkeerd token. |
| 401 | `device_revoked` | Apparaat is ingetrokken. |
| 403 | `host_only` | Endpoint alleen bereikbaar vanaf de host (§5.6). |
| 404 | `video_not_found` | Onbekende of verwijderde video. |
| 404 | `variant_not_found` | `variant_id` hoort niet bij deze video. |
| 404 | `track_not_found` | Ondertitelspoor hoort niet bij deze video. |
| 404 | `channel_not_found` | Onbekend of verwijderd kanaal. |
| 404 | `thumbnail_not_found` | Geen thumbnail beschikbaar of te genereren. |
| 404 | `avatar_not_found` | Kanaal heeft geen avatarbestand. |
| 404 | `pair_request_not_found` | Onbekend verzoek of `device_id` komt niet overeen. |
| 404 | `device_not_found` | Onbekend apparaat. |
| 409 | `pair_request_not_pending` | Verzoek is niet (meer) in status `pending`. |
| 409 | `subtitle_not_convertible` | Spoor is bitmap-gebaseerd of conversie naar tekst mislukt. |
| 410 | `cursor_expired` | Paginatiecursor verlopen of ongeldig. |
| 413 | `payload_too_large` | Body groter dan 8 MiB of meer dan 5000 sync-rijen. |
| 415 | `unsupported_media_type` | Verkeerde Content-Type. |
| 416 | `range_not_satisfiable` | Ongeldige of meervoudige byte-range. |
| 422 | `invalid_sync_row` | Een sync-rij schendt het schema; niets is toegepast. |
| 422 | `invalid_config` | Configuratie ongeldig; niets is gewijzigd. |
| 426 | `client_version_unsupported` | MAJOR-versie client ≠ server. |
| 429 | `rate_limited` | Limiet overschreden; zie `Retry-After`. |
| 500 | `internal_error` | Onverwachte serverfout. |
| 503 | `media_offline` | Bestand staat op een onbereikbare root (`Retry-After: 30`). |
| 503 | `server_busy` | Maximum aantal gelijktijdige streams bereikt (`Retry-After: 5`). |

---

## 7. REST API-referentie (`/api/v1`)

### 7.0 Overzicht

| Methode | Pad | Toegang |
|---|---|---|
| GET | `/health` | Open |
| POST | `/pair/request` | Open (vereist `X-OneTube-Device-Id`, `X-OneTube-Client-Version`) |
| GET | `/pair/pending` | Host-only |
| POST | `/pair/approve/{request_id}` | Host-only |
| POST | `/pair/reject/{request_id}` | Host-only |
| GET | `/pair/status/{request_id}` | Open (vereist `X-OneTube-Device-Id`, `X-OneTube-Client-Version`) |
| GET | `/pair/devices` | Host-only |
| DELETE | `/pair/devices/{device_id}` | Host-only, of het geauthenticeerde apparaat zelf |
| GET | `/library/catalog` | Pair-token |
| GET | `/library/video/{video_id}` | Pair-token |
| GET, HEAD | `/stream/{video_id}` | Pair-token |
| GET, HEAD | `/subtitles/{video_id}/{track_id}` | Pair-token |
| GET, HEAD | `/media/thumbnail/{video_id}` | Pair-token |
| GET, HEAD | `/media/avatar/{channel_id}` | Pair-token |
| POST | `/sync` | Pair-token |
| GET | `/admin/config` | Host-only |
| PUT | `/admin/config` | Host-only |
| POST | `/admin/rescan` | Host-only |
| GET | `/admin/metrics` | Host-only |

### 7.1 `GET /health`

Geen authenticatie vereist. Als alle drie de authenticatieheaders aanwezig zijn, worden ze gecontroleerd en wordt het resultaat in `auth` gemeld (het endpoint geeft dan nooit 401/426).

`200`:

```json
{
  "status": "ok",
  "server_id": "6f1c2d3e-4b5a-4c7d-8e9f-0a1b2c3d4e5f",
  "name": "mediaserver-woonkamer",
  "version": "2.0.0",
  "api_version": "v1",
  "server_time_ms": 1797066232000,
  "pairing_required": true,
  "scan_in_progress": false,
  "auth": "valid"
}
```

| Veld | Type | Regel |
|---|---|---|
| `status` | string | Altijd `ok`. |
| `server_time_ms` | integer | Servertijd (UTC, ms) op het moment van opbouwen van de response. Clients gebruiken dit voor klokcorrectie (§15.2). |
| `scan_in_progress` | boolean | `true` zolang een scan loopt. |
| `auth` | string | `none` (headers ontbreken), `valid`, `invalid` (formaat, token of apparaat onbekend), `revoked`, `version_unsupported`. |

### 7.2 `POST /pair/request`

Request:

```json
{"device_id":"2b7e1516-28ae-4d2a-a6f7-158809cf4f3c","device_name":"Pixel 8 van Ruben","platform":"android","client_version":"2.0.0"}
```

| Veld | Type | Regel |
|---|---|---|
| `device_id` | string | UUIDv4; MOET gelijk zijn aan `X-OneTube-Device-Id`, anders `400 invalid_parameter`. |
| `device_name` | string | 1–64 tekens na trimmen. |
| `platform` | string | `android` (ook Chromebook), `windows` of `linux`. |
| `client_version` | string | SemVer; MOET gelijk zijn aan `X-OneTube-Client-Version`. |

`202`:

```json
{"request_id":"9c4f3a10-5d2e-4b8a-9f61-3e7d2c1b0a95","status":"pending","short_code":"482913","expires_at_ms":1797066532000,"poll_interval_ms":1000}
```

`request_id` is een UUIDv4; `short_code` zijn 6 willekeurige decimale cijfers (voorloopnullen toegestaan); `expires_at_ms` = aanmaaktijd + 300000. Fouten: `400`, `426`, `429`.

### 7.3 `GET /pair/pending` (host-only)

`200`:

```json
{"requests":[{"request_id":"9c4f3a10-5d2e-4b8a-9f61-3e7d2c1b0a95","device_id":"2b7e1516-28ae-4d2a-a6f7-158809cf4f3c","device_name":"Pixel 8 van Ruben","platform":"android","client_version":"2.0.0","source_ip":"192.168.1.42","short_code":"482913","created_at_ms":1797066232000,"expires_at_ms":1797066532000,"already_paired":false}]}
```

Alleen verzoeken met status `pending`, gesorteerd op `created_at_ms` oplopend. `already_paired` is `true` als er een niet-ingetrokken `paired_devices`-rij voor het `device_id` bestaat.

### 7.4 `POST /pair/approve/{request_id}` en `POST /pair/reject/{request_id}` (host-only)

Geen body. `200`:

```json
{"request_id":"9c4f3a10-5d2e-4b8a-9f61-3e7d2c1b0a95","status":"approved"}
```

(`"status":"rejected"` bij reject.) Fouten: `404 pair_request_not_found`, `409 pair_request_not_pending`.

### 7.5 `GET /pair/status/{request_id}`

Header `X-OneTube-Device-Id` MOET gelijk zijn aan het `device_id` van het verzoek, anders `404 pair_request_not_found`. Rate-limit: 2 verzoeken per seconde per `request_id`.

`200`:

```json
{"request_id":"9c4f3a10-5d2e-4b8a-9f61-3e7d2c1b0a95","status":"approved","server_id":"6f1c2d3e-4b5a-4c7d-8e9f-0a1b2c3d4e5f","pair_token":"3f9a1c0000000000000000000000000000000000000000000000000000a1b2c3"}
```

| `status` | `pair_token` |
|---|---|
| `pending` | `null` |
| `approved` | Het token; uitsluitend in de eerste response na goedkeuring (§5.4). |
| `consumed` | `null` |
| `rejected` | `null` |
| `expired` | `null` |

### 7.6 `GET /pair/devices` (host-only)

`200`:

```json
{"devices":[{"device_id":"2b7e1516-28ae-4d2a-a6f7-158809cf4f3c","device_name":"Pixel 8 van Ruben","platform":"android","client_version":"2.0.0","paired_at_ms":1797066240000,"last_seen_at_ms":1797066300000,"last_ip":"192.168.1.42","revoked_at_ms":null}]}
```

Gesorteerd op `paired_at_ms` oplopend; ingetrokken apparaten worden meegeleverd.

### 7.7 `DELETE /pair/devices/{device_id}`

Toegestaan als host-only geldig (§5.6) **of** als het verzoek geldige authenticatieheaders heeft waarbij `X-OneTube-Device-Id` gelijk is aan `{device_id}` (zelf ontkoppelen). Anders `403 host_only`.

Effect: `revoked_at` = nu; volgende verzoeken van dat apparaat krijgen `401 device_revoked`. Een nieuwe goedgekeurde pairing zet `revoked_at` weer op `NULL`. `204` zonder body. Fout: `404 device_not_found`.

### 7.8 `GET /library/catalog`

| Parameter | Type | Standaard | Regel |
|---|---|---|---|
| `since` | integer ≥ 0 | `0` | `catalog_rev` uit de vorige afgeronde catalogusopvraging. `0` = volledige catalogus. |
| `type` | `video` \| `onetok` | afwezig | `video` → alleen `is_onetok = 0`; `onetok` → alleen `is_onetok = 1`; afwezig → beide. |
| `channel_id` | string | afwezig | Alleen video's van dit kanaal. |
| `q` | string, 1–200 tekens | afwezig | Full-text zoeken (§14.3). Verboden in combinatie met `since > 0` → `400 invalid_parameter`. |
| `limit` | integer 1–2000 | `500` | Maximaal aantal items (`videos` + `removed_video_ids`) per pagina. |
| `cursor` | string | afwezig | `next_cursor` uit de vorige pagina; alle andere parameters MOETEN identiek zijn aan die van de eerste pagina. |

`200`:

```json
{
  "catalog_rev": 18234,
  "min_catalog_rev": 0,
  "full_refresh_required": false,
  "channels": [
    {"channel_id":"ch_8ff2483f2fbaa6c8","name":"Rick Astley","has_avatar":true,"video_count":12,"onetok_count":0,"catalog_rev":18001}
  ],
  "videos": [
    {
      "video_id":"yt_dQw4w9WgXcQ","channel_id":"ch_8ff2483f2fbaa6c8","title":"Never Gonna Give You Up",
      "duration_ms":213000,"upload_date":"20091025","view_count":1600000000,"like_count":18000000,
      "is_onetok":false,"series_id":null,"series_title":null,"series_position":null,
      "width":1920,"height":1080,"has_subtitles":true,"has_thumbnail":true,"is_available":true,
      "added_at_ms":1797000000000,"catalog_rev":18001
    }
  ],
  "removed_video_ids": [],
  "removed_channel_ids": [],
  "next_cursor": null
}
```

**Semantiek:**

1. Bij de eerste pagina legt de server een momentopname vast: `snapshot_rev` = huidige `catalog_rev` uit `sync_meta`. Alle pagina's bevatten alleen rijen met `since < catalog_rev ≤ snapshot_rev`; het veld `catalog_rev` in de response is op elke pagina `snapshot_rev`.
2. Zonder `q`: video's (actief én verwijderd) worden geordend op (`catalog_rev`, `video_id`) oplopend. Actieve video's verschijnen in `videos`, verwijderde (`removed_at IS NOT NULL`) in `removed_video_ids`. Bij `since = 0` worden verwijderde video's weggelaten. De filters `type` en `channel_id` gelden voor verwijderde video's op basis van hun laatst bekende `is_onetok` en `channel_id`.
3. Met `q`: alleen actieve video's, geordend op relevantie (§14.3); `removed_*` zijn leeg.
4. `channels` staat alleen op de eerste pagina: zonder `q` alle actieve kanalen met `catalog_rev > since` (gefilterd op `channel_id` indien opgegeven); met `q` de kanalen van de video's in het resultaat. `removed_channel_ids` (alleen bij `since > 0`, alleen eerste pagina) bevat kanalen met `removed_at IS NOT NULL` en `since < catalog_rev ≤ snapshot_rev`. `video_count`/`onetok_count` tellen actieve video's.
5. `next_cursor` is `null` op de laatste pagina. Een cursor is 10 minuten geldig; daarna `410 cursor_expired` en begint de client opnieuw vanaf zijn laatst vastgelegde `since`.
6. **Volledige verversing:** als `since > 0` en (`since < min_catalog_rev` of `since > catalog_rev`), negeert de server `since`, levert de volledige actieve catalogus (als bij `since = 0`) en zet `full_refresh_required: true` op alle pagina's.
7. **Client-verwerking:** de client past alle pagina's toe en legt pas na de laatste pagina `sync_state.catalog_rev = catalog_rev` vast. Bij `since = 0` of `full_refresh_required` verwijdert de client na de laatste pagina alle server-catalogusrijen die in geen enkele pagina voorkwamen.
8. Elke wijziging aan een video (variant toegevoegd/verwijderd, sidecar gewijzigd, beschikbaarheid gewijzigd) verhoogt de globale `catalog_rev` met 1 en kent die nieuwe waarde toe aan de video. Hetzelfde geldt voor kanalen (naam, avatar, verwijdering).

**Velden van een catalogusvideo:**

| Veld | Type | Regel |
|---|---|---|
| `video_id` | string | §9.2. |
| `channel_id` | string | §9.3. |
| `title` | string | Niet leeg (§8.5). |
| `duration_ms` | integer | ≥ 0. |
| `upload_date` | string \| null | `YYYYMMDD`. |
| `view_count`, `like_count` | integer \| null | ≥ 0. |
| `is_onetok` | boolean | `true` als de primaire variant in een `onetok_roots`-root staat. |
| `series_id`, `series_title`, `series_position` | string, string, integer \| null | Alle drie gevuld of alle drie `null` (§8.3). |
| `width`, `height` | integer | Van de primaire variant; `0` als onbekend. |
| `has_subtitles` | boolean | Minstens één `subtitle_tracks`-rij. |
| `has_thumbnail` | boolean | Sidecar-afbeelding aanwezig, gegenereerde thumbnail in cache, of `generate_thumbnails = true`. |
| `is_available` | boolean | Minstens één variant staat op een bereikbare root. |
| `added_at_ms` | integer | Moment van eerste indexering. |
| `catalog_rev` | integer | Revisie van de laatste wijziging. |

### 7.9 `GET /library/video/{video_id}`

`200`: alle velden van een catalogusvideo (§7.8) plus:

```json
{
  "description": "The official video for “Never Gonna Give You Up” by Rick Astley.",
  "channel": {"channel_id":"ch_8ff2483f2fbaa6c8","name":"Rick Astley","has_avatar":true,"video_count":12,"onetok_count":0,"catalog_rev":18001},
  "variants": [
    {"variant_id":"va_1a2b3c4d5e6f7a8b","container":"mkv","width":1920,"height":1080,"video_codec":"vp9","audio_codec":"opus","bitrate_kbps":2650,"size_bytes":70563921,"etag":"\"4f0c2a9e8d7b6c5a4f3e2d1c0b9a8f7e\"","is_primary":true,"is_available":true}
  ],
  "subtitle_tracks": [
    {"track_id":"st_0d1e2f3a4b5c6d7e","variant_id":"va_1a2b3c4d5e6f7a8b","source":"embedded","codec":"subrip","kind":"text","language":"nl","label":"Nederlands","is_forced":false,"is_default_in_file":true}
  ],
  "chapters": [
    {"index":0,"start_ms":0,"end_ms":43000,"title":"Intro"}
  ],
  "sponsorblock_segments": [
    {"start_ms":0,"end_ms":4500,"category":"intro","action":"skip"}
  ],
  "comments": [
    {"rank":1,"comment_id":"UgzZ1a2b3c","author":"@voorbeeld","text":"Klassieker!","like_count":5120,"published_at_ms":1700000000000,"is_pinned":false}
  ]
}
```

Varianten gesorteerd volgens de primaire-variantvolgorde (§8.6); sporen op (`variant_id`, `source` met `embedded` vóór `sidecar`, `stream_index`, `label`); hoofdstukken op `index`; reacties op `rank`. Paden worden nooit aan clients geleverd. Fout: `404 video_not_found` (ook voor verwijderde video's). Een video op een offline root geeft `200` met `is_available: false`.

### 7.10 `GET /stream/{video_id}`

| Parameter | Type | Regel |
|---|---|---|
| `variant_id` | string | Optioneel. Specifieke variant. |
| `max_height` | integer 144–4320 | Optioneel. Genegeerd als `variant_id` is opgegeven. |

**Variantkeuze:** kandidaten = varianten van de video met `is_available = 1`.

1. Met `variant_id`: hoort de variant niet bij de video → `404 variant_not_found`; is hij niet beschikbaar → `503 media_offline`.
2. Zonder `variant_id`: filter kandidaten op `height ≤ max_height` (indien opgegeven). Is het resultaat niet leeg, kies de eerste volgens de primaire-variantvolgorde (§8.6); anders de kandidaat met de laagste `height` (gelijkspel: primaire-variantvolgorde).
3. Geen kandidaten → `503 media_offline`, `Retry-After: 30`.
4. Meer dan `max_concurrent_streams` actieve stream-responses → `503 server_busy`, `Retry-After: 5`.

**Responseheaders (200 en 206):** `Accept-Ranges: bytes`, `Content-Type` (`mkv` → `video/x-matroska`, `mp4` → `video/mp4`, `webm` → `video/webm`), `Content-Length`, `ETag`, `Last-Modified` (mtime van het bestand, RFC 9110 HTTP-date), `X-OneTube-Variant-Id`, `Cache-Control: private, no-transform`.

**ETag (sterk):** `"` + `sha256(variant_id + ":" + str(size_bytes) + ":" + str(mtime_ns))[:32]` + `"`.

**Range-regels:**

1. Ondersteund: precies één range in de vormen `bytes=a-b`, `bytes=a-` en `bytes=-n` → `206 Partial Content` met `Content-Range: bytes a-b/size`.
2. Meerdere ranges of een niet-vervulbare range → `416 range_not_satisfiable` met `Content-Range: bytes */size`.
3. `If-Range` met een ETag: komt die overeen → Range wordt toegepast (`206`); komt die niet overeen → volledige body `200`. `If-Range` met een HTTP-datum wordt behandeld als niet-overeenkomend (`200`).
4. Andere conditionele headers (`If-None-Match`, `If-Modified-Since`, …) worden op `/stream` genegeerd.
5. `HEAD` geeft dezelfde headers zonder body.
6. De server levert de originele bestandsbytes (direct play); er wordt niet getranscodeerd.

**Veilig hervatten van downloads (clients):**

1. De client schrijft naar `<doel>.part` en bewaart de `ETag` en de totale grootte uit de eerste response.
2. Hervatten: `Range: bytes={reeds_ontvangen}-` en `If-Range: {opgeslagen ETag}`.
3. Komt `206` terug, dan wordt aangevuld. Komt `200` terug, dan is het bestand op de server gewijzigd: de client gooit `.part` weg en schrijft de `200`-body vanaf byte 0.
4. Na voltooiing MOET de bestandsgrootte gelijk zijn aan de totale grootte; daarna atomaire hernoeming naar de definitieve naam en registratie als variant met `origin = 'download'`.
5. Bij `503` wacht de client `Retry-After` seconden voor een nieuwe poging.

### 7.11 `GET /subtitles/{video_id}/{track_id}`

| Parameter | Waarden | Standaard |
|---|---|---|
| `format` | `vtt` \| `srt` | `vtt` |

1. Het spoor MOET bij de video horen → anders `404 track_not_found`.
2. Tekstsporen (`kind = 'text'`, ingesloten of sidecar, uit elke container) worden met `ffmpeg` naar het gevraagde formaat geconverteerd en gecachet als `{cache_dir}/subtitles/{track_id}.{format}`.
3. `kind = 'bitmap'` of mislukte conversie → `409 subtitle_not_convertible`. Bitmap-sporen worden door de afspeler zelf uit de stream gerenderd (§12).
4. Content-Type: `text/vtt; charset=utf-8` of `application/x-subrip; charset=utf-8`. `ETag` = `"` + `sha256(track_id + ":" + format + ":" + str(variant_mtime_ns))[:32]` + `"`; `If-None-Match` → `304`. `Cache-Control: private, max-age=86400`.
5. Staat de bronvariant op een offline root en is er geen cache → `503 media_offline`.

### 7.12 `GET /media/thumbnail/{video_id}`

1. Bronvolgorde: (a) sidecar-afbeelding naast het bestand van de primaire variant, in deze volgorde: `{stem}.jpg`, `{stem}.jpeg`, `{stem}.webp`, `{stem}.png` (bestandsnaamvergelijking hoofdletterongevoelig), ongewijzigd geleverd; (b) gecachete gegenereerde thumbnail `{cache_dir}/thumbnails/{video_id}.jpg`; (c) als `generate_thumbnails = true`: genereer met `ffmpeg` één frame op 10% van `duration_ms`, geschaald naar maximaal 640 px breed met behoud van beeldverhouding, JPEG-kwaliteit 85, en cache het; (d) anders `404 thumbnail_not_found`.
2. Content-Type volgens het bestand (`image/jpeg`, `image/webp`, `image/png`). `ETag` = `"` + `sha256(video_id + ":" + str(bron_size) + ":" + str(bron_mtime_ns))[:32]` + `"`; `If-None-Match` → `304`. `Cache-Control: private, max-age=86400`.
3. Root offline en geen cache → `503 media_offline`.

### 7.13 `GET /media/avatar/{channel_id}`

1. Zoekt in de kanaalmap naar `avatar.jpg`, dan `avatar.png`, dan `avatar.webp` (hoofdletterongevoelig). Bestaat dezelfde kanaalmap in meerdere roots, dan wordt gezocht in configuratievolgorde: eerst `media_roots`, daarna `onetok_roots`, elk in lijstvolgorde.
2. Geen bestand → `404 avatar_not_found`; de client toont dan een gegenereerde avatar (eerste letter van de kanaalnaam op een kleur afgeleid van `channel_id`).
3. Content-Type, `ETag`, `If-None-Match` en `Cache-Control` als bij §7.12 (met `channel_id` in plaats van `video_id`).

### 7.14 `POST /sync`

Zie §15 voor het volledige protocol.

### 7.15 `GET /admin/config` en `PUT /admin/config` (host-only)

`GET` → `200` met het configuratieobject (§16.2). `PUT` vervangt het volledige object na validatie (§10.2) en geeft `200` met de opgeslagen configuratie. Bij een ongeldige configuratie → `422 invalid_config` met `details: {"field": "media_roots[1]", "reason": "overlaps_with:onetok_roots[0]"}`; er wordt niets gewijzigd. Als roots zijn gewijzigd, start de server automatisch een volledige scan.

### 7.16 `POST /admin/rescan` (host-only)

Request:

```json
{"root_ids":[],"confirm_removals_for_root_ids":["rt_5e8d1c2b3a4f6e7d"]}
```

| Veld | Type | Regel |
|---|---|---|
| `root_ids` | array van string | Te scannen roots; leeg = alle roots. |
| `confirm_removals_for_root_ids` | array van string | Roots in status `suspect` (§10.4) waarvoor de beheerder de verwijderingen bevestigt. |

`202`: `{"scan_id":"0b6e7d2a-91c3-4f5e-a8d4-6c2b1e0f9a37","status":"queued"}`. Loopt er al een scan, dan `202` met de `scan_id` van die scan en `"status":"already_running"`; de bevestigingen worden aan de lopende scan toegevoegd.

### 7.17 `GET /admin/metrics` (host-only)

Vereist host-only toegang (§5.6), inclusief loopback, geldige `Host`-header en `X-OneTube-Host-Request: 1`.

`200`:

```json
{
  "uptime_s": 86400,
  "server_time_ms": 1797066232000,
  "video_count": 4210,
  "onetok_count": 655,
  "channel_count": 87,
  "active_streams": 2,
  "paired_devices": 4,
  "pending_pair_requests": 0,
  "db_size_bytes": 52428800,
  "global_rev": 99120,
  "min_tombstone_rev": 1200,
  "catalog_rev": 18234,
  "min_catalog_rev": 0,
  "last_tombstone_purge_at_ms": 1797040000000,
  "sleep_inhibited": true,
  "prefetch_ram_bytes": 12582912,
  "busy_503_count": 0,
  "live_watch_active": true,
  "local_ipv4_addresses": ["192.168.1.10", "192.168.137.1"],
  "scan": {"in_progress": false, "last_started_at_ms": 1797060000000, "last_finished_at_ms": 1797060420000},
  "roots": [
    {"root_id":"rt_5e8d1c2b3a4f6e7d","path":"D:\\Media\\YouTube","kind":"media","status":"online","active_variant_count":4890,"pending_removal_count":0,"last_scan_finished_at_ms":1797060420000}
  ]
}
```

| Veld | Type | Regel |
|---|---|---|
| `video_count` | integer | Aantal actieve video's met `is_onetok = 0`. |
| `onetok_count` | integer | Aantal actieve video's met `is_onetok = 1`. |
| `sleep_inhibited` | boolean | `true` zolang de server slaapstand van het OS onderdrukt (bijv. tijdens actieve streams of scans). |
| `prefetch_ram_bytes` | integer | Huidig RAM-gebruik in bytes van actieve stream-prefetchbuffers (≥ 0). |
| `busy_503_count` | integer | Cumulatief aantal `503 server_busy`-antwoorden sinds serverstart (≥ 0). |
| `live_watch_active` | boolean | `true` als de bestandssysteem-watcher (`live_watch_enabled = true`) actief draait. |
| `local_ipv4_addresses` | array van string | Alle actieve, niet-loopback lokale IPv4-adressen van de host (inclusief Wi-Fi, Ethernet, mobiele hotspot, USB-tethering, Bluetooth PAN en `169.254.0.0/16`), zodat het Host-dashboard ze direct toont voor handmatige koppeling (§3, §4.4). |

---

## 8. Mediamodel

### 8.1 Roots

1. **`media_roots`**: mappen met gewone video's (`is_onetok = 0`).
2. **`onetok_roots`**: mappen met short-form clips (`is_onetok = 1`), alleen getoond op Android.
3. **`cache_dir`**: servercache voor thumbnails en ondertitels.
4. Op Android kiest de gebruiker lokale roots via SAF (`ACTION_OPEN_DOCUMENT_TREE` met persistente URI-rechten), elk van soort `media` of `onetok`. Op desktop kiest de gebruiker lokale mappen van uitsluitend soort `media`.

### 8.2 Bestandsherkenning

Een bestand is een **mediabestand** als alle volgende regels gelden:

1. Het is een regulier bestand (of een bestands-symlink waarvan het opgeloste doel binnen dezelfde root ligt, §10.1) met grootte > 0.
2. De extensie is, hoofdletterongevoelig, `.mkv`, `.mp4` of `.webm`.
3. De bestandsnaam en geen enkele bovenliggende map binnen de root begint met `.`.

Mappen-symlinks en NTFS-junctions worden niet gevolgd. Onvolledige downloads (`.part`, `.ytdl`, `.tmp`) vallen automatisch af door regel 2.

### 8.3 Maphiërarchie-conventie (identiek op Server, Android SAF en Desktop)

```
<root>/
├── Kanaalnaam/                     ← 1e submap = Kanaal
│   ├── avatar.jpg                  ← optioneel (.jpg / .png / .webp)
│   ├── Losse video [dQw4w9WgXcQ].mkv          ← losse upload (nooit een wachtrij)
│   ├── Losse video [dQw4w9WgXcQ].info.json    ← sidecar
│   └── Serienaam/                  ← 2e submap = Map-playlist / Serie
│       ├── Aflevering 01.mp4       ← serievideo (krijgt serie-wachtrij)
│       └── Extra/Making-of.mp4     ← dieper genest: hoort bij serie "Serienaam"
└── Bestand direct in root.mp4      ← kanaal "Uncategorized"
```

1. **Kanaal** = naam van de 1e submap onder de root. Bestanden direct in de root krijgen de vaste kanaalnaam `Uncategorized`.
2. **Losse upload** = mediabestand direct in de kanaalmap: `series_id = NULL`. Krijgt NOOIT een afspeelwachtrij (§13.3).
3. **Serie** = 2e submap (direct in de kanaalmap). Alle mediabestanden in die map en in al haar submappen (ongeacht diepte) behoren tot die serie.
4. `series_title` = mapnaam van de serie (ongewijzigd). `series_id` = §9.4.
5. `series_position` = 1-gebaseerde positie na natuurlijke sortering (§8.7) van de paden van de seriebestanden **relatief aan de seriemap**, over alle actieve video's van die serie.
6. In `onetok_roots` geldt dezelfde kanaalregel, maar `series_id`, `series_title` en `series_position` zijn altijd `NULL`.

### 8.4 Sidecar `.info.json`

Zoekvolgorde per mediabestand `X.ext` met stam `X`: (1) `X.info.json` (yt-dlp-standaard), (2) `X.ext.info.json`. Het eerste bestaande bestand wordt gebruikt. Ongeldige JSON of verkeerde typen per veld worden genegeerd (dat veld valt terug op de standaard); de scan gaat altijd door.

| Sidecarveld (yt-dlp) | Catalogusveld | Regel |
|---|---|---|
| `title` | `videos.title` | Niet-lege string na trimmen. |
| `view_count` | `videos.view_count` | Integer ≥ 0. |
| `like_count` | `videos.like_count` | Integer ≥ 0. |
| `upload_date` | `videos.upload_date` | String die voldoet aan `^\d{8}$`. |
| `description` | `videos.description` | String; standaard `""`. |
| `duration` | `videos.duration_ms` | Alleen als `ffprobe` geen duur levert: `round(duration × 1000)`. |
| `comments` | `comments_cache` | Zie hieronder. |
| `chapters` | `chapters` | `[{start_time, end_time, title}]` in seconden → `round(× 1000)`. Zonder sidecar-hoofdstukken worden ingesloten containerhoofdstukken (`ffprobe -show_chapters`) gebruikt. |
| `sponsorblock_chapters` | `videos.sponsorblock_json` | `[{start_time, end_time, category, type}]` → `[{"start_ms","end_ms","category","action"}]` met `action` = `type` (`skip`, `mute`, `poi`, `chapter`). |

**Top 100 reacties:** neem alleen hoofdreacties (`parent` ontbreekt of is `"root"`); sorteer op `is_pinned` aflopend, `like_count` aflopend (ontbrekend = 0), `timestamp` aflopend (ontbrekend = 0), `id` oplopend; neem de eerste 100 en ken `rank` 1–100 toe. `published_at` = `timestamp × 1000` of `NULL`.

**Sidecar bij meerdere varianten:** de sidecar van de primaire variant (§8.6); heeft die geen sidecar, dan de eerste variant in primaire-variantvolgorde die er wel een heeft.

### 8.5 Titel zonder sidecar

Weergavetitel = stam van het bestand, waarbij achtereenvolgens:

1. de laatste overeenkomst van `\[[A-Za-z0-9_-]{11}\]` wordt vervangen door één spatie;
2. alle overeenkomsten van `(?i)(?<![^ _.()\[\]-])(144|240|360|480|540|576|720|1080|1440|2160|4320)p([0-9]{2,3})?(?![^ _.()\[\]-])` worden verwijderd (vervangen door de lege string);
3. elke `_` door een spatie wordt vervangen;
4. elke overeenkomst van `\(\s*\)` of `\[\s*\]` (leeg haakjespaar) door één spatie wordt vervangen;
5. reeksen witruimte tot één spatie worden samengevoegd;
6. een spatie direct na `(` of `[` en direct vóór `)` of `]` wordt verwijderd, en begin/eind worden getrimd.

Is het resultaat leeg, dan is de titel de ongewijzigde stam. Voorbeelden (bindend): `Never Gonna Give You Up (Live) [dQw4w9WgXcQ] 1080p` → `Never Gonna Give You Up (Live)`; `My New PC_720p` → `My New PC`; `Épisode 01 - Début!! (360p)` → `Épisode 01 - Début!!`; `Concert (Live 720p) [4K]` → `Concert (Live) [4K]`; `Page 300p x720p` → `Page 300p x720p`.

### 8.6 Varianten en primaire variant

1. Alle mediabestanden die tot dezelfde `video_id` leiden (§9.2), zijn **varianten** van één video (bijv. `Titel_720p.mp4` en `Titel_1080p.mkv`).
2. **Primaire-variantvolgorde** (bindend, ongeacht beschikbaarheid): `height` aflopend, `size_bytes` aflopend, root-configuratie-index oplopend (`media_roots` vóór `onetok_roots`, elk in lijstvolgorde), `rel_path` oplopend op UTF-8-bytes.
3. De eerste variant is de **primaire variant**. Kanaal, serie, `is_onetok`, `width`, `height` en de sidecar van de video komen van de primaire variant.

### 8.7 Natuurlijke sortering

Splits elke string in afwisselende reeksen van ASCII-cijfers (`[0-9]+`) en niet-cijfers. Vergelijk reeks voor reeks: cijferreeksen numeriek (bij gelijke waarde wint de kortere reeks, dus `1` vóór `01`); niet-cijferreeksen na kleine-letterconversie (zoals in §9.1 stap 2) op Unicode-codepunt. Bij volledige gelijkheid beslist de vergelijking van de oorspronkelijke UTF-8-bytes.

---

## 9. Deterministische ID's

**Kernregel:** `video_id`, `channel_id` en `series_id` worden NOOIT afgeleid van een OS-bestandspad, schijfletter, mountpunt of Android `content://`-URI. Ze zijn uitsluitend afhankelijk van bestandsnaam en mapnamen **binnen** de root, zodat Server, Android SAF en Desktop voor dezelfde bestanden dezelfde ID's berekenen en 3-way sync werkt.

### 9.1 Normalisatiefunctie `norm(s)`

1. Unicode-normalisatie **NFKC**.
2. Kleine letters met de volledige Unicode-casemapping, taalonafhankelijk: Python `str.lower()`, Kotlin `lowercase(Locale.ROOT)`, Java `toLowerCase(Locale.ROOT)`.
3. Vervang elk teken waarvan de Unicode-hoofdcategorie **niet** `L` (letter), `M` (combinatieteken) of `N` (cijfer) is door één spatie (U+0020). Daarmee worden leestekens, symbolen, `_`, `-`, haakjes en alle witruimte spaties.
4. Verwijder resolutietags met één globale vervanging van de regex (zelfde gedrag in Python `re` en Java/Kotlin `Regex`):
   `(^| )(144|240|360|480|540|576|720|1080|1440|2160|4320)p([0-9]{2,3})?(?= |$)` → `" "`.
5. Voeg reeksen spaties samen tot één spatie en verwijder spaties aan begin en eind.

### 9.2 `video_id`

1. `stem` = bestandsnaam zonder de laatste extensie.
2. Zoek in `stem` alle overeenkomsten van `\[([A-Za-z0-9_-]{11})\]`. Is er minstens één, dan is `video_id = "yt_" + <groep 1 van de laatste overeenkomst>` (hoofdlettergevoelig, ongewijzigd).
3. Anders:
   - `norm_channel = norm(kanaalnaam)` (§8.3, inclusief `Uncategorized`);
   - `norm_title` = de genormaliseerde namen van alle mappen tussen kanaalmap en bestand, gevolgd door `norm(stem)`, samengevoegd met `/`. Voor een losse upload is dat alleen `norm(stem)`; voor `Serie/Aflevering 01.mp4` is dat `norm("Serie") + "/" + norm("Aflevering 01")`;
   - `video_id = "loc_" + sha256(norm_channel + "/" + norm_title).hexdigest()[:16]`.

> De mapnamen binnen het kanaal maken deel uit van `norm_title` zodat identiek genaamde afleveringen in verschillende series (bijv. `Seizoen 1/Aflevering 01` en `Seizoen 2/Aflevering 01`) verschillende video's blijven. Dit zijn genormaliseerde mapnamen relatief aan de kanaalmap, geen OS-pad of URI; ze zijn identiek op alle platforms.

Formaat: `^yt_[A-Za-z0-9_-]{11}$` of `^loc_[0-9a-f]{16}$`.

### 9.3 `channel_id`

`channel_id = "ch_" + sha256(norm(kanaalnaam)).hexdigest()[:16]`. Formaat `^ch_[0-9a-f]{16}$`. Weergavenaam van het kanaal (`channels.name`) = van alle verschillende, ongewijzigde kanaalmapnamen die via de primaire varianten van de actieve video's naar deze `channel_id` leiden (bijv. `Linus Tech Tips` en `Linus  Tech-Tips`), de naam die in natuurlijke sortering (§8.7) als eerste komt. `channels.norm_name` = `norm(kanaalnaam)`. `has_avatar` in de API = `avatar_ext IS NOT NULL`.

### 9.4 `series_id`

`series_id = "se_" + sha256(norm(kanaalnaam) + "/" + norm(seriemapnaam)).hexdigest()[:16]`. Formaat `^se_[0-9a-f]{16}$`.

### 9.5 Indexer-lokale ID's (nooit gesynchroniseerd)

Deze ID's mogen paden bevatten omdat ze uitsluitend binnen één indexer gelden en nooit in gesynchroniseerde tabellen voorkomen.

| ID | Formule | Formaat |
|---|---|---|
| Server-root `root_id` | `"rt_" + sha256(str(Path(root).resolve()))[:16]` | `^rt_[0-9a-f]{16}$` |
| Lokale root op client | `"lr_" + sha256(tree-URI of absoluut pad)[:16]` | `^lr_[0-9a-f]{16}$` |
| Servervariant `variant_id` | `"va_" + sha256(root_id + "/" + rel_path)[:16]`; `rel_path` = POSIX-pad relatief aan de root | `^va_[0-9a-f]{16}$` |
| Lokale variant op client | `"lv_" + sha256(root_id + "/" + rel_path)[:16]`; `rel_path` = mapnamen vanaf de tree-root met `/` | `^lv_[0-9a-f]{16}$` |
| Gedownloade variant | `"dl_"` + de 16 hex-tekens van de bron-`va_`-ID | `^dl_[0-9a-f]{16}$` |
| Ondertitelspoor `track_id` | Ingesloten: `"st_" + sha256(variant_id + "/e:" + str(stream_index))[:16]`; sidecar: `"st_" + sha256(variant_id + "/s:" + sidecarbestandsnaam)[:16]` | `^st_[0-9a-f]{16}$` |
| `playlist_id` | `"pl_"` + 32 hex-tekens van een UUIDv4 zonder koppeltekens, of exact `pl_watch_later` | `^pl_([0-9a-f]{32}|watch_later)$` |

### 9.6 Testvectoren (bindend)

Elke implementatie (Server, Android, Desktop) MOET exact deze uitkomsten produceren. Paden zijn relatief aan een root.

| # | Relatief pad | `norm_channel` | `norm_title` | `video_id` | `channel_id` |
|---|---|---|---|---|---|
| 1 | `Rick Astley/Never Gonna Give You Up [dQw4w9WgXcQ].mkv` | `rick astley` | n.v.t. | `yt_dQw4w9WgXcQ` | `ch_8ff2483f2fbaa6c8` |
| 2 | `Rick Astley/Live/Never Gonna Give You Up (Live) [dQw4w9WgXcQ] 1080p.webm` | `rick astley` | n.v.t. | `yt_dQw4w9WgXcQ` | `ch_8ff2483f2fbaa6c8` |
| 3 | `Linus Tech Tips/My New PC_720p.mp4` | `linus tech tips` | `my new pc` | `loc_eeeb18c26532dbd9` | `ch_863dc1996730959b` |
| 4 | `Linus Tech Tips/My New PC_1080p.mkv` | `linus tech tips` | `my new pc` | `loc_eeeb18c26532dbd9` | `ch_863dc1996730959b` |
| 5 | `Linus  Tech-Tips/My  New PC!!.mp4` | `linus tech tips` | `my new pc` | `loc_eeeb18c26532dbd9` | `ch_863dc1996730959b` |
| 6 | `Café Ünïcode/Épisode 01 - Début!! (360p).webm` (NFC) | `café ünïcode` | `épisode 01 début` | `loc_c2a28b4775b4225c` | `ch_e8a1933626ee7e5e` |
| 7 | Zelfde als #6 maar in NFD (decomposed) | `café ünïcode` | `épisode 01 début` | `loc_c2a28b4775b4225c` | `ch_e8a1933626ee7e5e` |
| 8 | `Kookkanaal/Seizoen 1/Aflevering 01_720p60.mp4` | `kookkanaal` | `seizoen 1/aflevering 01` | `loc_3be6136fd0920ec3` | `ch_b92edcb9a2ce7a7a` |
| 9 | `Kookkanaal/Seizoen 2/Aflevering 01_720p60.mp4` | `kookkanaal` | `seizoen 2/aflevering 01` | `loc_eb561e1e26140950` | `ch_b92edcb9a2ce7a7a` |
| 10 | `Losse clip [geen-yt-id].mp4` (direct in root) | `uncategorized` | `losse clip geen yt id` | `loc_8e9085844e210c2b` | `ch_770a5f097cd8e61e` |
| 11 | `ＦＵＬＬ　ＷＩＤＴＨ/Ｔｅｓｔ　１０８０ｐ.mkv` (full-width) | `full width` | `test` | `loc_8f3b3d2270b27f10` | `ch_920c47335ffea2f5` |

Serie-ID's: `Kookkanaal/Seizoen 1` → `se_0c0ea7b246393ad0`; `Kookkanaal/Seizoen 2` → `se_9f747942103d2716`.

Regexcontrole stap 4: `norm`-tussenresultaat `foo 720p 1080p60 bar 300p 720px` wordt na stap 4 en 5 `foo bar 300p 720px`.

---

## 10. Scanner, padbeveiliging en losgekoppelde schijven

### 10.1 Path-traversal-beveiliging

1. Netwerkclients sturen **nooit** paden; alle endpoints werken met ID's die de server via de database naar `root + rel_path` vertaalt. Paden komen alleen binnen via host-only `PUT /admin/config`.
2. Vóór **elke** bestands- of configuratiebewerking (lezen van media, sidecars, avatars, thumbnails, ondertitels; schrijven/lezen in de cache; opslaan van roots) berekent de server `doel = Path(kandidaat).resolve()` en controleert dat er een `toegestaan` bestaat in `{Path(r).resolve() for r in media_roots + onetok_roots + [cache_dir]}` waarvoor `doel.is_relative_to(toegestaan)` waar is. Zo niet → de bewerking wordt geweigerd (voor API-verzoeken `404` van het betreffende type, gelogd als beveiligingsincident).
3. Omdat `resolve()` symlinks volgt, wordt een symlink die buiten de toegestane roots wijst automatisch geweigerd. Bestands-symlinks MOETEN bovendien binnen **dezelfde** root uitkomen als waar de link staat (§8.2).
4. Cachebestandsnamen worden uitsluitend opgebouwd uit gevalideerde ID's (regex uit §9) en een vaste extensie.
5. Op Windows is de vergelijking hoofdletterongevoelig (`WindowsPath`); UNC-paden zijn toegestaan.

### 10.2 Configuratievalidatie (`PUT /admin/config`)

1. Elke root en `cache_dir` is een absoluut pad. Een root die op dat moment niet bestaat, wordt geaccepteerd en krijgt status `offline`.
2. Geen enkele root mag gelijk zijn aan, binnen liggen van, of een ouder zijn van een andere root (over `media_roots` en `onetok_roots` samen).
3. `cache_dir` mag niet gelijk zijn aan, binnen liggen van, of een ouder zijn van een root.
4. Geen root en geen `cache_dir` mag een schijf- of bestandssysteemroot zijn (`C:\`, `/`).
5. Wordt een root uit de configuratie verwijderd, dan worden alle varianten uit die root verwijderd (expliciete beheerdersactie; de bescherming van §10.4 geldt hier niet).

### 10.3 Scanverloop

1. Volledige scan bij serverstart, na elke rootwijziging, na `POST /admin/rescan` en elke `scan_interval_minutes` minuten (0 = geen periodieke scan). Indien `live_watch_enabled = true` (§16.2), bewaakt de server online roots daarnaast met een bestandssysteem-watcher voor incrementele updates (`live_watch_active` in §7.17). Er loopt nooit meer dan één scan tegelijk.
2. Per root wordt eerst de status bepaald (§10.4), daarna worden alle mediabestanden doorlopen.
3. Wijzigingsdetectie per variant op (`size_bytes`, `mtime_ns`); bij een wijziging worden `ffprobe`-gegevens en sporen opnieuw bepaald. Sidecars worden opnieuw gelezen als hun `mtime_ns` afwijkt van `info_mtime_ns`.
4. Alle wijzigingen van één root worden in één schrijftransactie vastgelegd; elke gewijzigde video en elk gewijzigd kanaal krijgt een nieuwe `catalog_rev` (§7.8 punt 8).
5. Een video zonder resterende varianten krijgt `removed_at` = nu (catalogus-tombstone). Een kanaal zonder actieve video's krijgt `removed_at` = nu. Verschijnt een verwijderde video of kanaal opnieuw, dan wordt `removed_at = NULL`.

### 10.4 Losgekoppelde of onbereikbare schijven (bindend)

De scanner markeert NOOIT video's uit een root als verwijderd wanneer die root tijdelijk niet gemount of onbereikbaar is. Rootstatus per scan:

| Status | Voorwaarde | Gevolg |
|---|---|---|
| `offline` | Rootpad bestaat niet, is geen map, geeft een fout bij het openen, **of** de scan vindt 0 mediabestanden terwijl de database ≥ 1 actieve variant voor deze root heeft (leeg mountpunt). | Geen verwijderingen. Alle varianten van de root: `is_available = 0`. |
| `degraded` | De root is leesbaar, maar tijdens het doorlopen treedt een I/O- of rechtenfout op (behalve `FileNotFoundError` voor een bestand dat tussen opsommen en `stat` verdween). | Toevoegingen en wijzigingen worden verwerkt; **geen verwijderingen**. |
| `suspect` | Volledige foutloze scan, maar ≥ 10 varianten én ≥ 50% van de actieve varianten van de root ontbreken. | Geen verwijderingen totdat de beheerder ze bevestigt via `confirm_removals_for_root_ids` (§7.16). `pending_removal_count` in metrics. |
| `online` | Volledige foutloze scan zonder bovenstaande voorwaarden. | Ontbrekende varianten worden verwijderd; varianten krijgen `is_available = 1`. |

1. Een video is `is_available = 1` zodra minstens één variant beschikbaar is.
2. Wordt een offline root weer bereikbaar, dan worden de varianten bij de eerstvolgende scan weer beschikbaar (met nieuwe `catalog_rev`).
3. Streams naar een offline variant → `503 media_offline`, `Retry-After: 30`.
4. **Clients passen dezelfde regels toe** op hun lokale roots: een Android-SAF-root waarvan de persistente URI-rechten zijn vervallen of waarvan het opslagmedium (SD-kaart, USB) is verwijderd, en een desktopmap op een losgekoppelde schijf, zijn `offline`; hun lokale indexrijen worden niet verwijderd.

---

## 11. Platformverschillen

| Aspect | Android (telefoon, tablet, Chromebook) | Desktop/Laptop (Windows, Linux) |
|---|---|---|
| Navigatie | Home, **OneTok**, Abonnementen, Bibliotheek | Home, Abonnementen, Bibliotheek (geen OneTok/Shorts-tabblad) |
| `is_onetok = 1` | Uitsluitend in het OneTok-tabblad | Nooit zichtbaar; catalogus altijd met `type=video` opgevraagd |
| Lokale roots | `media` en `onetok` via SAF | Alleen `media` |
| Host-beheerpaneel | Nee | Ja, alleen als de server op dezelfde machine draait (loopback); kan alle configuratie inclusief `onetok_roots` beheren ten behoeve van Android-clients |
| Downloads voor offline gebruik | Ja (`origin = 'download'`) | Ja (`origin = 'download'`) |

1. Op Android verschijnen clips met `is_onetok = 1` **niet** in Home, zoeken, kanaalpagina's, de abonnementenfeed of serie-wachtrijen; ze verschijnen uitsluitend in het OneTok-tabblad.
2. **OneTok-feed:** verticaal pagineren, één clip per scherm, automatisch afspelen en herhalen. Clips met een actieve `video_reactions`-rij waarbij `not_interested = 1` worden uitgesloten. Volgorde: eerst clips zonder `watch_history`-rij of met `completed = 0`, daarna bekeken clips; binnen elke groep willekeurig, met een seed die per app-sessie vast is.
3. Chromebook gebruikt dezelfde Android-app met een aangepaste layout voor grote schermen en toetsenbord/muis.

---

## 12. Ondertitels

1. Server en alle clients ondersteunen alle standaard ingesloten ondertitelformaten in `.mkv`, `.mp4` en `.webm` zonder beperking per container, waaronder SubRip (`subrip`), ASS/SSA (`ass`, `ssa`), WebVTT (`webvtt`), `tx3g`/`mov_text`, TTML (`ttml`), en bitmapformaten PGS (`hdmv_pgs_subtitle`), VobSub (`dvd_subtitle`) en DVB (`dvb_subtitle`).
2. Sidecar-ondertitels naast een mediabestand: `{stem}.{taal}.{ext}` of `{stem}.{ext}` met `ext` ∈ `srt`, `vtt`, `ass`, `ssa`. `taal` is een BCP-47-tag (bijv. `nl`, `en-US`); zonder taaldeel is `language = NULL`.
3. `kind = 'bitmap'` voor codecs `hdmv_pgs_subtitle`, `dvd_subtitle`, `dvb_subtitle`, `xsub`; alle andere codecs zijn `text`.
4. **Weergave:**
   - Ingesloten sporen in een gestreamd of lokaal bestand worden door de afspeler zelf uit de container gerenderd (Media3 op Android, libmpv op desktop), inclusief ASS-opmaak en bitmapsporen.
   - Sidecar-sporen van servervideo's laadt de client via `GET /subtitles/{video_id}/{track_id}?format=vtt` als extern spoor.
   - Sidecar-sporen van lokale bestanden laadt de client rechtstreeks uit het bestand.
5. **Ondertitels starten altijd standaard UIT.** Bij elke start van het afspelen is geen enkel spoor geselecteerd, ongeacht `default`- of `forced`-vlaggen in het bestand en ongeacht eerdere keuzes. Pas na een expliciete gebruikersactie wordt een spoor gekozen: zet de gebruiker ondertitels aan via de ondertitelknop zonder een specifiek spoor te kiezen, dan wordt het eerste spoor met `language` gelijk aan voorkeur `preferred_subtitle_language` geselecteerd, anders het eerste spoor in de volgorde van §7.9.

---

## 13. Afspeelregels

### 13.1 Home-feed en zoeken

Home toont actieve video's met `is_onetok = 0` (exclusief video's met een actieve `video_reactions`-rij waarbij `not_interested = 1`), gesorteerd op `upload_date` aflopend (`NULL` achteraan), dan `added_at` aflopend. Video's met `is_available = 0` worden grijs weergegeven en zijn niet afspeelbaar, tenzij er een variant met `origin = 'download'` of `'local'` bestaat.

### 13.2 Kijkgeschiedenis

1. Tijdens afspelen schrijft de client `watch_history` maximaal elke 10 seconden en bovendien bij pauze, stoppen en het einde van de video.
2. `completed = 1` zodra `position_ms ≥ 0,95 × duration_ms`.
3. Hervatten: bestaat er een rij met `completed = 0` en `position_ms ≥ 5000`, dan start het afspelen op `position_ms`; anders op 0.
4. `watch_count` wordt met 1 verhoogd bij elke nieuwe afspeelstart van de video (niet bij hervatten na pauze).
5. Verwijderen uit de geschiedenis = tombstone (§15).

### 13.3 Wachtrijen

| Situatie | Wachtrij |
|---|---|
| Losse upload (`series_id IS NULL`) buiten een playlist | **Geen** wachtrij; na afloop stopt het afspelen. |
| Serievideo (`series_id IS NOT NULL`) | Alle beschikbare video's met hetzelfde `series_id`, op `series_position`, startend bij de gekozen video. Automatisch door naar de volgende als voorkeur `autoplay_series = true` (standaard). |
| Video gestart vanuit een gebruikersplaylist | Alle actieve items van die playlist op `position`, startend bij het gekozen item; video's die niet beschikbaar zijn worden overgeslagen. |

### 13.4 SponsorBlock

Segmenten worden op de tijdlijn getoond. Segmenten met `action = "skip"` en een `category` in voorkeur `sponsorblock_autoskip` worden automatisch overgeslagen.

---

## 14. SQLite-schema

### 14.1 Verbindingsinstellingen

Op server, Android en Desktop, bij **elke** geopende verbinding:

```sql
PRAGMA journal_mode = WAL;
PRAGMA foreign_keys = ON;
PRAGMA busy_timeout = 5000;
PRAGMA synchronous = NORMAL;
```

Bij netjes afsluiten (server: SIGINT/SIGTERM/Windows-console-close; desktop: afsluiten van de app; Android: wanneer het app-proces naar de achtergrond gaat en bij het sluiten van de database):

```sql
PRAGMA wal_checkpoint(TRUNCATE);
```

Schemaversie: `PRAGMA user_version = 1;`. Bestandsnaam: `onetube.db` (locaties in §16). De server gebruikt één schrijfverbinding (alle schrijfacties geserialiseerd) en meerdere leesverbindingen.

### 14.2 Catalogustabellen (gedeeld)

```sql
CREATE TABLE channels (
    channel_id   TEXT    PRIMARY KEY
                 CHECK (length(channel_id) = 19 AND substr(channel_id, 1, 3) = 'ch_'
                        AND substr(channel_id, 4) NOT GLOB '*[^0-9a-f]*'),
    name         TEXT    NOT NULL,
    norm_name    TEXT    NOT NULL,
    avatar_ext   TEXT    CHECK (avatar_ext IN ('jpg', 'png', 'webp')),
    catalog_rev  INTEGER NOT NULL DEFAULT 0,
    created_at   INTEGER NOT NULL,
    updated_at   INTEGER NOT NULL,
    removed_at   INTEGER
);

CREATE TABLE videos (
    row_id            INTEGER PRIMARY KEY,
    video_id          TEXT    NOT NULL UNIQUE
                      CHECK ((length(video_id) = 14 AND substr(video_id, 1, 3) = 'yt_'
                              AND substr(video_id, 4) NOT GLOB '*[^A-Za-z0-9_-]*')
                          OR (length(video_id) = 20 AND substr(video_id, 1, 4) = 'loc_'
                              AND substr(video_id, 5) NOT GLOB '*[^0-9a-f]*')),
    channel_id        TEXT    NOT NULL REFERENCES channels(channel_id),
    title             TEXT    NOT NULL,
    description       TEXT    NOT NULL DEFAULT '',
    duration_ms       INTEGER NOT NULL DEFAULT 0 CHECK (duration_ms >= 0),
    upload_date       TEXT    CHECK (upload_date IS NULL
                                     OR (length(upload_date) = 8 AND upload_date NOT GLOB '*[^0-9]*')),
    view_count        INTEGER CHECK (view_count IS NULL OR view_count >= 0),
    like_count        INTEGER CHECK (like_count IS NULL OR like_count >= 0),
    is_onetok         INTEGER NOT NULL DEFAULT 0 CHECK (is_onetok IN (0, 1)),
    series_id         TEXT,
    series_title      TEXT,
    series_position   INTEGER CHECK (series_position IS NULL OR series_position >= 1),
    width             INTEGER NOT NULL DEFAULT 0,
    height            INTEGER NOT NULL DEFAULT 0,
    has_subtitles     INTEGER NOT NULL DEFAULT 0 CHECK (has_subtitles IN (0, 1)),
    has_thumbnail     INTEGER NOT NULL DEFAULT 0 CHECK (has_thumbnail IN (0, 1)),
    sponsorblock_json TEXT    NOT NULL DEFAULT '[]',
    is_available      INTEGER NOT NULL DEFAULT 1 CHECK (is_available IN (0, 1)),
    added_at          INTEGER NOT NULL,
    updated_at        INTEGER NOT NULL,
    catalog_rev       INTEGER NOT NULL DEFAULT 0,
    removed_at        INTEGER,
    CHECK ((series_id IS NULL AND series_title IS NULL AND series_position IS NULL)
        OR (series_id IS NOT NULL AND series_title IS NOT NULL AND series_position IS NOT NULL)),
    CHECK (is_onetok = 0 OR series_id IS NULL)
);
CREATE INDEX idx_videos_catalog_rev ON videos(catalog_rev);
CREATE INDEX idx_videos_channel     ON videos(channel_id);
CREATE INDEX idx_videos_series      ON videos(series_id, series_position) WHERE series_id IS NOT NULL;
CREATE INDEX idx_videos_feed        ON videos(is_onetok, upload_date DESC, added_at DESC) WHERE removed_at IS NULL;

CREATE TABLE video_variants (
    variant_id    TEXT    PRIMARY KEY,
    video_id      TEXT    NOT NULL REFERENCES videos(video_id) ON DELETE CASCADE,
    origin        TEXT    NOT NULL CHECK (origin IN ('server', 'local', 'download')),
    root_id       TEXT,
    rel_path      TEXT,
    location      TEXT,
    container     TEXT    NOT NULL CHECK (container IN ('mkv', 'mp4', 'webm')),
    width         INTEGER NOT NULL DEFAULT 0,
    height        INTEGER NOT NULL DEFAULT 0,
    video_codec   TEXT,
    audio_codec   TEXT,
    bitrate_kbps  INTEGER,
    size_bytes    INTEGER NOT NULL CHECK (size_bytes > 0),
    mtime_ns      INTEGER,
    info_mtime_ns INTEGER,
    etag          TEXT,
    is_primary    INTEGER NOT NULL DEFAULT 0 CHECK (is_primary IN (0, 1)),
    is_available  INTEGER NOT NULL DEFAULT 1 CHECK (is_available IN (0, 1)),
    CHECK ((origin = 'server' AND location IS NULL)
        OR (origin IN ('local', 'download') AND location IS NOT NULL))
);
CREATE INDEX idx_variants_video ON video_variants(video_id);
CREATE UNIQUE INDEX idx_variants_root_path ON video_variants(root_id, rel_path) WHERE root_id IS NOT NULL;

CREATE TABLE subtitle_tracks (
    track_id           TEXT    PRIMARY KEY,
    video_id           TEXT    NOT NULL REFERENCES videos(video_id) ON DELETE CASCADE,
    variant_id         TEXT    NOT NULL REFERENCES video_variants(variant_id) ON DELETE CASCADE,
    source             TEXT    NOT NULL CHECK (source IN ('embedded', 'sidecar')),
    stream_index       INTEGER,
    sidecar_name       TEXT,
    codec              TEXT    NOT NULL,
    kind               TEXT    NOT NULL CHECK (kind IN ('text', 'bitmap')),
    language           TEXT,
    label              TEXT    NOT NULL,
    is_forced          INTEGER NOT NULL DEFAULT 0 CHECK (is_forced IN (0, 1)),
    is_default_in_file INTEGER NOT NULL DEFAULT 0 CHECK (is_default_in_file IN (0, 1)),
    CHECK (source = 'sidecar' OR stream_index IS NOT NULL)
);
CREATE INDEX idx_subtitles_video ON subtitle_tracks(video_id);

CREATE TABLE chapters (
    video_id  TEXT    NOT NULL REFERENCES videos(video_id) ON DELETE CASCADE,
    idx       INTEGER NOT NULL CHECK (idx >= 0),
    start_ms  INTEGER NOT NULL CHECK (start_ms >= 0),
    end_ms    INTEGER NOT NULL,
    title     TEXT    NOT NULL,
    PRIMARY KEY (video_id, idx),
    CHECK (end_ms > start_ms)
);

CREATE TABLE comments_cache (
    video_id     TEXT    NOT NULL REFERENCES videos(video_id) ON DELETE CASCADE,
    rank         INTEGER NOT NULL CHECK (rank BETWEEN 1 AND 100),
    comment_id   TEXT    NOT NULL,
    author       TEXT    NOT NULL,
    text         TEXT    NOT NULL,
    like_count   INTEGER NOT NULL DEFAULT 0 CHECK (like_count >= 0),
    published_at INTEGER,
    is_pinned    INTEGER NOT NULL DEFAULT 0 CHECK (is_pinned IN (0, 1)),
    PRIMARY KEY (video_id, rank)
);
```

Regels:

1. Op de server hebben alle `video_variants` `origin = 'server'` en zijn `root_id`, `rel_path`, `mtime_ns` en `etag` altijd gevuld; `sidecar_name` is gevuld voor elk sidecar-spoor. Op clients hebben gecachete servervarianten `root_id = NULL`, `rel_path = NULL`, `mtime_ns = NULL` en de `etag` uit de API.
2. `label` van een spoor = de `title`-tag uit de container indien aanwezig, anders de taalnaam van `language`, anders `Spoor {n}` met n = 1-gebaseerde volgorde.
3. Clients verwijderen catalogusrijen fysiek (geen `removed_at` op clients; die kolom blijft daar `NULL`).

### 14.3 Full-Text Search

```sql
CREATE VIRTUAL TABLE videos_fts USING fts5(
    video_id UNINDEXED,
    title,
    channel_name,
    description,
    tokenize = 'unicode61 remove_diacritics 2'
);

CREATE TRIGGER videos_fts_ai AFTER INSERT ON videos BEGIN
    INSERT INTO videos_fts(rowid, video_id, title, channel_name, description)
    VALUES (new.row_id, new.video_id, new.title,
            (SELECT name FROM channels WHERE channel_id = new.channel_id), new.description);
END;

CREATE TRIGGER videos_fts_ad AFTER DELETE ON videos BEGIN
    DELETE FROM videos_fts WHERE rowid = old.row_id;
END;

CREATE TRIGGER videos_fts_au AFTER UPDATE OF title, description, channel_id ON videos BEGIN
    UPDATE videos_fts
       SET title        = new.title,
           description  = new.description,
           channel_name = (SELECT name FROM channels WHERE channel_id = new.channel_id)
     WHERE rowid = new.row_id;
END;

CREATE TRIGGER channels_fts_au AFTER UPDATE OF name ON channels BEGIN
    UPDATE videos_fts
       SET channel_name = new.name
     WHERE rowid IN (SELECT row_id FROM videos WHERE channel_id = new.channel_id);
END;
```

**Zoekquery (identiek op server en clients):**

1. `q` → trimmen → NFKC → splitsen op witruimte → uit elk token alle `"`-tekens verwijderen → lege tokens weglaten → maximaal de eerste 10 tokens.
2. Geen tokens over → `400 invalid_parameter`.
3. Elk token wordt `"token"*`; de tokens worden met één spatie samengevoegd (impliciete AND, prefix-match). Gebruikersinvoer wordt zo nooit als FTS5-syntaxis geïnterpreteerd.
4. `SELECT v.* FROM videos_fts f JOIN videos v ON v.row_id = f.rowid WHERE videos_fts MATCH :query AND v.removed_at IS NULL [AND type/channel-filters] ORDER BY bm25(videos_fts, 0.0, 10.0, 5.0, 1.0), v.video_id`.

### 14.4 Gesynchroniseerde tabellen (gedeeld)

```sql
CREATE TABLE watch_history (
    video_id        TEXT    PRIMARY KEY,
    position_ms     INTEGER NOT NULL DEFAULT 0 CHECK (position_ms >= 0),
    duration_ms     INTEGER NOT NULL DEFAULT 0 CHECK (duration_ms >= 0),
    completed       INTEGER NOT NULL DEFAULT 0 CHECK (completed IN (0, 1)),
    watch_count     INTEGER NOT NULL DEFAULT 1 CHECK (watch_count >= 0),
    last_watched_at INTEGER NOT NULL,
    updated_at      INTEGER NOT NULL,
    deleted_at      INTEGER,
    device_id       TEXT    NOT NULL,
    sync_rev        INTEGER NOT NULL DEFAULT 0,
    CHECK (deleted_at IS NULL OR deleted_at = updated_at)
);

CREATE TABLE video_reactions (
    video_id       TEXT    PRIMARY KEY,
    reaction       INTEGER CHECK (reaction IS NULL OR reaction IN (1, -1)),
    not_interested INTEGER NOT NULL DEFAULT 0 CHECK (not_interested IN (0, 1)),
    updated_at     INTEGER NOT NULL,
    deleted_at     INTEGER,
    device_id      TEXT    NOT NULL,
    sync_rev       INTEGER NOT NULL DEFAULT 0,
    CHECK (deleted_at IS NULL OR deleted_at = updated_at),
    CHECK (deleted_at IS NOT NULL OR reaction IS NOT NULL OR not_interested = 1)
);

CREATE TABLE playlists (
    playlist_id TEXT    PRIMARY KEY,
    title       TEXT    NOT NULL CHECK (length(title) BETWEEN 1 AND 150),
    description TEXT    NOT NULL DEFAULT '' CHECK (length(description) <= 5000),
    created_at  INTEGER NOT NULL,
    updated_at  INTEGER NOT NULL,
    deleted_at  INTEGER,
    device_id   TEXT    NOT NULL,
    sync_rev    INTEGER NOT NULL DEFAULT 0,
    CHECK (deleted_at IS NULL OR deleted_at = updated_at)
);

CREATE TABLE playlist_items (
    playlist_id TEXT    NOT NULL,
    video_id    TEXT    NOT NULL,
    position    REAL    NOT NULL,
    added_at    INTEGER NOT NULL,
    updated_at  INTEGER NOT NULL,
    deleted_at  INTEGER,
    device_id   TEXT    NOT NULL,
    sync_rev    INTEGER NOT NULL DEFAULT 0,
    PRIMARY KEY (playlist_id, video_id),
    CHECK (deleted_at IS NULL OR deleted_at = updated_at)
);

CREATE TABLE channel_subscriptions (
    channel_id    TEXT    PRIMARY KEY,
    subscribed_at INTEGER NOT NULL,
    updated_at    INTEGER NOT NULL,
    deleted_at    INTEGER,
    device_id     TEXT    NOT NULL,
    sync_rev      INTEGER NOT NULL DEFAULT 0,
    CHECK (deleted_at IS NULL OR deleted_at = updated_at)
);

CREATE TABLE user_preferences_sync (
    pref_key    TEXT    PRIMARY KEY CHECK (length(pref_key) BETWEEN 1 AND 64),
    value_json  TEXT    NOT NULL CHECK (length(value_json) <= 4096),
    updated_at  INTEGER NOT NULL,
    deleted_at  INTEGER,
    device_id   TEXT    NOT NULL,
    sync_rev    INTEGER NOT NULL DEFAULT 0,
    CHECK (deleted_at IS NULL OR deleted_at = updated_at)
);
```

**Alleen op de server** (indexen voor delta-pull en opschoning), voor elk van de zes tabellen `T`:

```sql
CREATE INDEX idx_watch_history_rev          ON watch_history(sync_rev);
CREATE INDEX idx_video_reactions_rev        ON video_reactions(sync_rev);
CREATE INDEX idx_playlists_rev              ON playlists(sync_rev);
CREATE INDEX idx_playlist_items_rev         ON playlist_items(sync_rev);
CREATE INDEX idx_channel_subscriptions_rev  ON channel_subscriptions(sync_rev);
CREATE INDEX idx_user_preferences_sync_rev  ON user_preferences_sync(sync_rev);

CREATE INDEX idx_watch_history_tomb         ON watch_history(deleted_at)         WHERE deleted_at IS NOT NULL;
CREATE INDEX idx_video_reactions_tomb       ON video_reactions(deleted_at)       WHERE deleted_at IS NOT NULL;
CREATE INDEX idx_playlists_tomb             ON playlists(deleted_at)             WHERE deleted_at IS NOT NULL;
CREATE INDEX idx_playlist_items_tomb        ON playlist_items(deleted_at)        WHERE deleted_at IS NOT NULL;
CREATE INDEX idx_channel_subscriptions_tomb ON channel_subscriptions(deleted_at) WHERE deleted_at IS NOT NULL;
CREATE INDEX idx_user_preferences_sync_tomb ON user_preferences_sync(deleted_at) WHERE deleted_at IS NOT NULL;
```

**Alleen op clients** (dirty-vlag), voor elk van de zes tabellen:

```sql
ALTER TABLE watch_history         ADD COLUMN is_dirty INTEGER NOT NULL DEFAULT 0 CHECK (is_dirty IN (0, 1));
ALTER TABLE video_reactions       ADD COLUMN is_dirty INTEGER NOT NULL DEFAULT 0 CHECK (is_dirty IN (0, 1));
ALTER TABLE playlists             ADD COLUMN is_dirty INTEGER NOT NULL DEFAULT 0 CHECK (is_dirty IN (0, 1));
ALTER TABLE playlist_items        ADD COLUMN is_dirty INTEGER NOT NULL DEFAULT 0 CHECK (is_dirty IN (0, 1));
ALTER TABLE channel_subscriptions ADD COLUMN is_dirty INTEGER NOT NULL DEFAULT 0 CHECK (is_dirty IN (0, 1));
ALTER TABLE user_preferences_sync ADD COLUMN is_dirty INTEGER NOT NULL DEFAULT 0 CHECK (is_dirty IN (0, 1));

CREATE INDEX idx_watch_history_dirty         ON watch_history(is_dirty)         WHERE is_dirty = 1;
CREATE INDEX idx_video_reactions_dirty       ON video_reactions(is_dirty)       WHERE is_dirty = 1;
CREATE INDEX idx_playlists_dirty             ON playlists(is_dirty)             WHERE is_dirty = 1;
CREATE INDEX idx_playlist_items_dirty        ON playlist_items(is_dirty)        WHERE is_dirty = 1;
CREATE INDEX idx_channel_subscriptions_dirty ON channel_subscriptions(is_dirty) WHERE is_dirty = 1;
CREATE INDEX idx_user_preferences_sync_dirty ON user_preferences_sync(is_dirty) WHERE is_dirty = 1;
```

(Een client MAG de kolom `is_dirty` direct in `CREATE TABLE` opnemen; het resulterende schema MOET gelijkwaardig zijn.)

**Betekenis van de sync-kolommen:**

| Kolom | Server | Client |
|---|---|---|
| `updated_at` | Tijdstip van de laatste wijziging (klok-gecorrigeerd door de schrijvende client, §15.2). | Idem. |
| `deleted_at` | `NULL` = actief; anders tombstone met `deleted_at = updated_at`. | Idem. |
| `device_id` | Apparaat dat de winnende versie schreef. | Idem. |
| `sync_rev` | Globale, strikt oplopende revisie, toegekend bij elke serverschrijfactie (één teller `global_rev` over alle zes tabellen). | **Basisrevisie**: de `sync_rev` van de serverversie waarop de lokale rij gebaseerd is; `0` = nooit met de server gesynchroniseerd. |
| `is_dirty` | Bestaat niet. | `1` = lokale wijziging nog niet door de server verwerkt. |

**Sleutels en regels per tabel:**

| Tabel | Sleutel | Bijzonderheden |
|---|---|---|
| `watch_history` | `video_id` | Zie §13.2. |
| `video_reactions` | `video_id` | `reaction`: `1` = like, `-1` = dislike, `NULL` = geen like/dislike; `not_interested`: `1` = "Niet geïnteresseerd" (`true` in JSON), `0` = normaal (`false` in JSON). Een actieve rij (`deleted_at IS NULL`) heeft verplicht `reaction IS NOT NULL` of `not_interested = 1`; worden zowel reactie als "Niet geïnteresseerd" weggehaald, dan wordt de rij een tombstone (`deleted_at = updated_at`). |
| `playlists` | `playlist_id` | `pl_watch_later` is de vaste "Later kijken"-playlist; clients maken die aan met `title` `Later kijken` als hij niet bestaat. Een playlist verwijderen = tombstone op de playlist én op al zijn items, met hetzelfde `updated_at`. |
| `playlist_items` | (`playlist_id`, `video_id`) | Een video staat maximaal één keer in een playlist. Items van een playlist met tombstone worden niet getoond. `position` is een fractionele index: achteraan toevoegen = `max(position) + 1024.0` (lege playlist: `1024.0`); tussen a en b = `(a + b) / 2`; wordt een verschil kleiner dan `1e-9`, dan hernummert de client alle actieve items van die playlist naar `1024.0 × i` (i = 1, 2, …) als gewone wijzigingen. |
| `channel_subscriptions` | `channel_id` | Opzeggen = tombstone. |
| `user_preferences_sync` | `pref_key` | `pref_key` voldoet aan `^[a-z][a-z0-9_]{0,63}$`; `value_json` is geldige JSON. Onbekende sleutels worden ongewijzigd bewaard en gesynchroniseerd. |

Synchroniseerde tabellen hebben **geen** foreign keys naar catalogustabellen: een `video_id` of `channel_id` mag verwijzen naar media die alleen lokaal (SAF/desktop) of nog niet geïndexeerd bestaan.

**Bekende voorkeuren:**

| `pref_key` | JSON-type en domein | Standaard (bij afwezigheid) |
|---|---|---|
| `preferred_subtitle_language` | string (BCP-47) of `null` | `null` |
| `playback_speed` | number, 0.25–3.0 | `1.0` |
| `autoplay_series` | boolean | `true` |
| `preferred_max_height` | integer uit {144, 240, 360, 480, 720, 1080, 1440, 2160, 4320} of `null` (= hoogst beschikbaar) | `null` |
| `sponsorblock_autoskip` | array van SponsorBlock-categorieën (string) | `["sponsor"]` |
| `theme` | `"system"` \| `"light"` \| `"dark"` \| `"amoled_dark"` \| `"dark_gray"` | `"amoled_dark"` |
| `accent_color` | string, RGB-hex `^#[0-9A-Fa-f]{6}$` | `"#FF0000"` |
| `volume_normalization` | boolean | `false` |
| `subtitle_display_mode` | `"roll_up_two_lines"` \| `"replace_on_next"` | `"roll_up_two_lines"` |
| `custom_category_keywords` | JSON-object met categorie (string) → array van trefwoorden (strings) | `{}` |

### 14.5 Alleen-servertabellen

```sql
CREATE TABLE server_info (
    key   TEXT PRIMARY KEY CHECK (key IN ('server_id', 'created_at')),
    value TEXT NOT NULL
);

CREATE TABLE sync_meta (
    key   TEXT    PRIMARY KEY CHECK (key IN ('global_rev', 'min_tombstone_rev', 'catalog_rev',
                                             'min_catalog_rev', 'last_purge_at')),
    value INTEGER NOT NULL
);
INSERT INTO sync_meta(key, value) VALUES
    ('global_rev', 0), ('min_tombstone_rev', 0), ('catalog_rev', 0),
    ('min_catalog_rev', 0), ('last_purge_at', 0);

CREATE TABLE paired_devices (
    device_id      TEXT    PRIMARY KEY,
    device_name    TEXT    NOT NULL,
    platform       TEXT    NOT NULL CHECK (platform IN ('android', 'windows', 'linux')),
    client_version TEXT    NOT NULL,
    token_hash     TEXT    NOT NULL CHECK (length(token_hash) = 64),
    paired_at      INTEGER NOT NULL,
    last_seen_at   INTEGER,
    last_ip        TEXT,
    revoked_at     INTEGER
);

CREATE TABLE pair_requests (
    request_id     TEXT    PRIMARY KEY,
    device_id      TEXT    NOT NULL,
    device_name    TEXT    NOT NULL,
    platform       TEXT    NOT NULL CHECK (platform IN ('android', 'windows', 'linux')),
    client_version TEXT    NOT NULL,
    source_ip      TEXT    NOT NULL,
    short_code     TEXT    NOT NULL CHECK (length(short_code) = 6),
    status         TEXT    NOT NULL CHECK (status IN ('pending', 'approved', 'rejected', 'expired', 'consumed')),
    created_at     INTEGER NOT NULL,
    decided_at     INTEGER,
    expires_at     INTEGER NOT NULL
);
CREATE INDEX idx_pair_requests_status ON pair_requests(status, created_at);

CREATE TABLE media_roots_state (
    root_id                TEXT    PRIMARY KEY,
    path                   TEXT    NOT NULL UNIQUE,
    kind                   TEXT    NOT NULL CHECK (kind IN ('media', 'onetok')),
    config_index           INTEGER NOT NULL,
    status                 TEXT    NOT NULL CHECK (status IN ('online', 'offline', 'degraded', 'suspect')),
    active_variant_count   INTEGER NOT NULL DEFAULT 0,
    pending_removal_count  INTEGER NOT NULL DEFAULT 0,
    last_online_at         INTEGER,
    last_scan_finished_at  INTEGER
);
```

1. `server_info.server_id` wordt bij de eerste start eenmalig gevuld met een nieuwe UUIDv4.
2. Pair-requests in een eindstatus worden 7 dagen na `decided_at` (of `expires_at`) verwijderd.
3. `config_index` = positie in de gecombineerde lijst `media_roots + onetok_roots`.

### 14.6 Alleen-clienttabellen

```sql
CREATE TABLE sync_state (
    singleton                INTEGER PRIMARY KEY CHECK (singleton = 1),
    device_id                TEXT    NOT NULL,
    server_id                TEXT,
    server_name              TEXT,
    server_host              TEXT,
    http_port                INTEGER NOT NULL DEFAULT 8765,
    last_sync_rev            INTEGER NOT NULL DEFAULT 0,
    catalog_rev              INTEGER NOT NULL DEFAULT 0,
    clock_offset_ms          INTEGER NOT NULL DEFAULT 0,
    clock_offset_measured_at INTEGER,
    last_sync_at             INTEGER,
    last_discovery_at        INTEGER
);

CREATE TABLE local_roots (
    root_id       TEXT    PRIMARY KEY,
    kind          TEXT    NOT NULL CHECK (kind IN ('media', 'onetok')),
    location      TEXT    NOT NULL UNIQUE,
    display_name  TEXT    NOT NULL,
    status        TEXT    NOT NULL CHECK (status IN ('online', 'offline', 'degraded', 'suspect')),
    last_scan_at  INTEGER
);

ALTER TABLE videos ADD COLUMN in_server_catalog INTEGER NOT NULL DEFAULT 0 CHECK (in_server_catalog IN (0, 1));
ALTER TABLE videos ADD COLUMN in_local_index    INTEGER NOT NULL DEFAULT 0 CHECK (in_local_index IN (0, 1));
```

1. `local_roots.location` = SAF-tree-URI (Android) of absoluut pad (desktop). Op desktop is `kind` altijd `media`.
2. Een video-rij op een client wordt verwijderd zodra `in_server_catalog = 0` en `in_local_index = 0` en er geen variant met `origin = 'download'` meer is. Een kanaal-rij wordt verwijderd zodra er geen video naar verwijst.
3. Metadata van een video die zowel op de server als lokaal bestaat, komt van de server; lokale varianten (`origin = 'local'`) en downloads blijven als extra varianten gekoppeld.
4. Het pair-token staat **niet** in `sync_state` (§5.3).

---

## 15. 3-way sync-protocol

### 15.1 Principe

- **Basis** = de serverversie waarop de lokale rij gebaseerd is (client-`sync_rev`).
- **Lokaal** = de client-rij met `is_dirty = 1`.
- **Server** = de huidige serverrij.

De server is de enige scheidsrechter. Heeft de serverrij sinds de basis niet gewijzigd, dan wint de lokale wijziging zonder meer (fast-forward). Heeft de serverrij wél gewijzigd, dan is er een conflict en gelden de regels uit §15.5.

### 15.2 Klokverschil-correctie

1. Bij elke response van `GET /health` en `POST /sync` noteert de client `t0` (lokale epoch-ms vlak vóór verzenden) en `t1` (vlak na ontvangst). `rtt = t1 − t0`.
2. Alleen als `rtt ≤ 2000`: `local_epoch_ms = t0 + floor(rtt / 2)` en `clock_offset_ms = server_time_ms − local_epoch_ms`. De client slaat `clock_offset_ms` en `clock_offset_measured_at = t1` op in `sync_state`.
3. `gecorrigeerd_nu = lokale_epoch_ms_nu + clock_offset_ms`. Zonder ooit gemeten waarde is `clock_offset_ms = 0`.
4. **Schrijfregel** voor elke lokale wijziging van een gesynchroniseerde rij: `updated_at = max(gecorrigeerd_nu, vorige_updated_at_van_die_rij + 1)`; bij verwijderen ook `deleted_at = updated_at`. Daarna `is_dirty = 1` en `device_id` = eigen `device_id`. Daardoor is `updated_at` per rij strikt oplopend.
5. **Servergrens:** de server vervangt bij elke ontvangen rij een `updated_at` (en `deleted_at`) die groter is dan `server_nu + 300000` door `server_nu`.

### 15.3 Request

```json
{
  "device_id": "2b7e1516-28ae-4d2a-a6f7-158809cf4f3c",
  "last_sync_rev": 99050,
  "cursor": null,
  "client_time_ms": 1797066231200,
  "changes": {
    "watch_history": [
      {"video_id":"yt_dQw4w9WgXcQ","position_ms":61000,"duration_ms":213000,"completed":false,"watch_count":3,"last_watched_at":1797066230000,"updated_at":1797066230000,"deleted_at":null,"device_id":"2b7e1516-28ae-4d2a-a6f7-158809cf4f3c","sync_rev":99012}
    ],
    "video_reactions": [
      {"video_id":"loc_eeeb18c26532dbd9","reaction":null,"not_interested":true,"updated_at":1797066230500,"deleted_at":null,"device_id":"2b7e1516-28ae-4d2a-a6f7-158809cf4f3c","sync_rev":0}
    ],
    "playlists": [],
    "playlist_items": [],
    "channel_subscriptions": [],
    "user_preferences_sync": []
  }
}
```

| Veld | Regel |
|---|---|
| `device_id` | MOET gelijk zijn aan `X-OneTube-Device-Id`, anders `400 invalid_parameter`. |
| `last_sync_rev` | `sync_state.last_sync_rev` (laatste volledig verwerkte `server_rev`); `0` bij de eerste sync. |
| `cursor` | `null`, of `next_cursor` uit de vorige response voor de volgende pagina. Bij een niet-lege `cursor` MOET `changes` voor alle zes tabellen leeg zijn en `last_sync_rev` gelijk aan die van de eerste pagina, anders `400 invalid_parameter`. |
| `client_time_ms` | Lokale (ongecorrigeerde) epoch-ms; alleen voor diagnostiek. |
| `changes` | Object met precies de zes tabelsleutels; elke waarde een array van rijen met `is_dirty = 1`. Kolommen exact als §14.4 zonder `is_dirty`; booleans (`completed`, `not_interested`) als JSON-boolean; `reaction` in `video_reactions` is `1`, `-1` of `null`; `sync_rev` = basisrevisie. Totaal maximaal 5000 rijen per request (`413 payload_too_large`); meer dirty rijen worden over opeenvolgende sync-cycli verdeeld. |

**Validatie:** elke rij wordt gevalideerd tegen de kolomtypen, CHECK-constraints (inclusief de eis op `video_reactions` dat een actieve rij minstens `reaction != null` of `not_interested == true` heeft) en ID-formaten. Eén ongeldige rij → `422 invalid_sync_row` met `details: {"table": "...", "index": 0, "field": "..."}`; er wordt niets toegepast. De server negeert de `device_id` in rijen en gebruikt `X-OneTube-Device-Id`.

### 15.4 Response

```json
{
  "server_time_ms": 1797066232000,
  "server_rev": 99122,
  "min_tombstone_rev": 1200,
  "full_resync_required": false,
  "push_applied": true,
  "push_results": [
    {"table":"watch_history","key":{"video_id":"yt_dQw4w9WgXcQ"},"result":"merged",
     "row":{"video_id":"yt_dQw4w9WgXcQ","position_ms":64000,"duration_ms":213000,"completed":false,"watch_count":3,"last_watched_at":1797066230000,"updated_at":1797066230000,"deleted_at":null,"device_id":"2b7e1516-28ae-4d2a-a6f7-158809cf4f3c","sync_rev":99121}},
    {"table":"video_reactions","key":{"video_id":"loc_eeeb18c26532dbd9"},"result":"accepted",
     "row":{"video_id":"loc_eeeb18c26532dbd9","reaction":null,"not_interested":true,"updated_at":1797066230500,"deleted_at":null,"device_id":"2b7e1516-28ae-4d2a-a6f7-158809cf4f3c","sync_rev":99122}}
  ],
  "changes": {
    "watch_history": [],
    "video_reactions": [],
    "playlists": [],
    "playlist_items": [],
    "channel_subscriptions": [],
    "user_preferences_sync": []
  },
  "next_cursor": null
}
```

| Veld | Regel |
|---|---|
| `server_time_ms` | Servertijd bij het opbouwen van de response (klokcorrectie, §15.2). |
| `server_rev` | `snapshot_rev` (zie hieronder); identiek op alle pagina's. De client legt dit pas na de laatste pagina vast als `last_sync_rev`. |
| `min_tombstone_rev` | Huidige waarde uit `sync_meta`. |
| `full_resync_required` | Zie §15.7. |
| `push_applied` | `false` als `full_resync_required` waar is of bij een vervolgpagina (`cursor` ≠ `null`); dan is `push_results` leeg. |
| `push_results` | Eén element per ontvangen rij (alleen op de eerste pagina): `table`, `key` (object met de sleutelkolommen), `result` ∈ `accepted` \| `merged` \| `rejected`, en `row` = de resulterende serverrij inclusief `sync_rev`. |
| `changes` | Rijen per tabel (alle zes sleutels altijd aanwezig). Incrementeel: alle rijen (actief én tombstone) met `last_sync_rev < sync_rev ≤ snapshot_rev`. Bij `last_sync_rev = 0` of `full_resync_required`: alleen actieve rijen met `sync_rev ≤ snapshot_rev`. |
| `next_cursor` | `null` op de laatste pagina. |

**Serververwerking (eerste pagina, één `BEGIN IMMEDIATE`-transactie):**

1. Authenticatie, validatie, bepalen van `full_resync_required` (§15.7).
2. Als `push_applied`: elke ontvangen rij verwerken volgens §15.5; elke schrijfactie krijgt `sync_rev = ++global_rev`.
3. `snapshot_rev = global_rev` (na stap 2).
4. Rijen voor `changes` selecteren, geordend op (`sync_rev`, tabelnaam, sleutel) oplopend, maximaal 5000 rijen per pagina over alle tabellen samen. Zijn er meer, dan krijgt de response een `next_cursor` die `snapshot_rev`, de modus en de positie codeert; vervolgpagina's leveren alleen rijen met `sync_rev ≤ snapshot_rev`. Een cursor is 10 minuten geldig (`410 cursor_expired`).

Rijen die tijdens het pagineren opnieuw wijzigen krijgen een `sync_rev > snapshot_rev` en komen bij de volgende sync-cyclus vanzelf mee.

### 15.5 Conflictoplossing (exact)

Notatie: `C` = ontvangen clientrij (na de servergrens van §15.2 punt 5), `base = C.sync_rev`, `S` = huidige serverrij. "Tombstone" = `deleted_at IS NOT NULL`. Omdat `deleted_at = updated_at`, wordt altijd op `updated_at` vergeleken.

| Stap | Voorwaarde | Uitkomst |
|---|---|---|
| 1 | `S` bestaat niet | `C` wordt opgeslagen (ook als tombstone) → `accepted`. |
| 2 | `S.sync_rev == base` (geen gelijktijdige wijziging) | Fast-forward: `C` vervangt `S` → `accepted`. |
| 3 | Beide tombstone | `C.updated_at > S.updated_at` → `C` → `accepted`; anders `S` blijft → `rejected`. |
| 4 | Precies één tombstone `T`, de ander actief `A` | **Tombstone wint van een oudere of gelijktijdige update:** `T.updated_at ≥ A.updated_at` → tombstone wint. **Nieuwere her-creatie herstelt de tombstone:** `A.updated_at > T.updated_at` → de actieve rij wint (met `deleted_at = NULL`). Winnaar `C` → `accepted`; winnaar `S` → `rejected`. |
| 5 | Beide actief, tabel `watch_history`, en `abs(C.updated_at − S.updated_at) ≤ 60000` | **Positie-merge** (zie hieronder) → `merged`. |
| 6 | Beide actief (overige gevallen) | **LWW:** hoogste `updated_at` wint; bij gelijkheid wint de rij met de lexicografisch grootste `device_id`. Winnaar `C` → `accepted`; winnaar `S` → `rejected`. |

**Positie-merge `watch_history` (stap 5):**

| Kolom | Resultaat |
|---|---|
| `position_ms` | `max(C, S)` |
| `duration_ms` | `max(C, S)` |
| `completed` | `C OR S` |
| `watch_count` | `max(C, S)` |
| `last_watched_at` | `max(C, S)` |
| `updated_at` | `max(C, S)` |
| `device_id` | `device_id` van de rij met de hoogste `updated_at`; bij gelijkheid de lexicografisch grootste `device_id` |
| `deleted_at` | `NULL` |

Bij `accepted` en `merged` schrijft de server de rij met een nieuwe `sync_rev`; bij `rejected` blijft `S` ongewijzigd (met zijn bestaande `sync_rev`). Stap 2 heeft voorrang op stappen 3–6. Een `base` groter dan `S.sync_rev` wordt als conflict behandeld (stappen 3–6). Voor `video_reactions` geldt stap 6 (LWW op de gehele rij, d.w.z. `reaction` en `not_interested` gezamenlijk) wanneer beide versies actief zijn; het weghalen van zowel `reaction` als `not_interested` schrijft een tombstone (`deleted_at = updated_at`) en volgt stappen 3–4.

### 15.6 Clientverwerking van een response

De client verwerkt elke pagina in één lokale transactie. Voor elke rij `R` uit `push_results[].row` en uit `changes`, met `L` = huidige lokale rij:

| Situatie | Actie |
|---|---|
| `L` bestaat niet | `R` invoegen met `is_dirty = 0`. |
| `L.is_dirty = 0` | `L` vervangen door `R`, `is_dirty = 0`. |
| `L.is_dirty = 1`, `L` zat in de push van dit request (`push_applied = true`) en `L.updated_at` is sindsdien niet veranderd | `L` vervangen door `R`, `is_dirty = 0`. |
| `L.is_dirty = 1` in alle andere gevallen (gewijzigd tijdens het request, niet meegestuurd, of `push_applied = false`) | Lokale waarden en `is_dirty = 1` behouden; `sync_rev` (basis) **niet** wijzigen, zodat de volgende push via §15.5 wordt opgelost. |

Na de laatste pagina (`next_cursor = null`): `sync_state.last_sync_rev = server_rev`, `last_sync_at` = nu. Zijn er nog dirty rijen, dan start direct een nieuwe sync-cyclus.

**Sync-momenten:** bij app-start, bij terugkeer naar de voorgrond, na herstel van de verbinding, 10 seconden na de laatste lokale wijziging (debounce), elke 5 minuten zolang de app op de voorgrond is, en best-effort bij naar de achtergrond gaan.

### 15.7 Tombstone-opschoning (365 dagen) en volledige her-sync

**Opschoning (server):** 60 seconden na het opstarten en daarna elke 24 uur, in één transactie:

1. `grens = server_nu − 31536000000` (365 × 24 × 3600 × 1000 ms).
2. `max_purged = MAX(sync_rev)` over alle zes tabellen van rijen met `deleted_at IS NOT NULL AND deleted_at < grens`.
3. Die rijen fysiek verwijderen.
4. Als `max_purged` niet `NULL` is: `min_tombstone_rev = max(min_tombstone_rev, max_purged)`.
5. Op dezelfde manier: catalogus-tombstones (`videos`/`channels` met `removed_at < grens`) verwijderen en `min_catalog_rev = max(min_catalog_rev, MAX(catalog_rev van verwijderde rijen))`.
6. `last_purge_at = server_nu`.

**Clients** verwijderen lokaal tombstones met `is_dirty = 0` en `deleted_at < gecorrigeerd_nu − 31536000000`. Dirty tombstones worden nooit lokaal verwijderd.

**`full_resync_required = true`** als (`0 < last_sync_rev < min_tombstone_rev`) of (`last_sync_rev > global_rev`, bijvoorbeeld na een serverreset). Dan:

1. De server past de push **niet** toe (`push_applied = false`, `push_results = []`).
2. De server levert de volledige actieve serverstaat (alleen rijen zonder tombstone, `sync_rev ≤ snapshot_rev`), gepagineerd.
3. De client verwerkt alle pagina's volgens §15.6 en houdt bij welke sleutels zijn ontvangen.
4. Na de laatste pagina verwijdert de client in één transactie fysiek alle lokale rijen met `is_dirty = 0` waarvan de sleutel niet is ontvangen. Dirty rijen blijven staan.
5. `last_sync_rev = server_rev`; daarna start direct een nieuwe sync-cyclus waarin de dirty rijen normaal worden gepusht.

`last_sync_rev = 0` (eerste sync) is géén volledige her-sync: de push wordt normaal toegepast en daarna wordt de volledige actieve staat geleverd.

### 15.8 Verplichte sync-testscenario's

`server/tests/` en de clienttests MOETEN minstens deze scenario's afdekken:

1. Fast-forward: client wijzigt rij op basis van de actuele serverrevisie → `accepted`, ook als `updated_at` kleiner is dan bij een andere client.
2. LWW: twee clients wijzigen dezelfde `playlists`-rij; de hoogste `updated_at` wint; bij gelijke `updated_at` wint de grootste `device_id`.
3. Tombstone vs. oudere update: delete op t = 1000, update op t = 900 → tombstone wint.
4. Gelijktijdig: delete en update beide op t = 1000 → tombstone wint.
5. Her-creatie: tombstone op t = 1000, nieuwe actieve rij op t = 1500 → rij is weer actief.
6. `watch_history` binnen 60 s: posities 61000 en 64000 → `merged`, positie 64000.
7. `watch_history` buiten 60 s → LWW.
8. Klokverschil: client-klok 10 minuten achter; geschreven `updated_at` ligt binnen de RTT-marge van de servertijd.
9. Toekomstklok: `updated_at` > server_nu + 300000 wordt begrensd op server_nu.
10. Opschoning: client met `0 < last_sync_rev < min_tombstone_rev` krijgt `full_resync_required: true` en verwijdert lokaal rijen die de server niet meer heeft.
11. Paginering: meer dan 5000 rijen; wijzigingen tijdens het pagineren komen in de volgende cyclus mee.
12. Serverwissel (§5.5): lokale staat wordt samengevoegd in de nieuwe server.
13. `video_reactions` met `not_interested = true` en `reaction = null`: geldig actief record; het uitzetten van zowel `reaction` als `not_interested` schrijft een tombstone; een actieve rij met `reaction = null` én `not_interested = false` wordt geweigerd met `422 invalid_sync_row`.

---

## 16. Configuratie en opslaglocaties

### 16.1 Locaties

| Component | Windows | Linux |
|---|---|---|
| Server-datamap | `%LOCALAPPDATA%\OneTube\server\` | `${XDG_DATA_HOME:-~/.local/share}/onetube/server/` |
| Desktop-datamap | `%LOCALAPPDATA%\OneTube\desktop\` | `${XDG_DATA_HOME:-~/.local/share}/onetube/desktop/` |

Inhoud server-datamap: `config.json`, `onetube.db` (+ `-wal`, `-shm`), `logs/`, en standaard `cache/` (standaardwaarde van `cache_dir`). Desktop-datamap: `onetube.db`, `downloads/`, `logs/`. Android: `onetube.db` in de app-databasemap; downloads in app-specifieke opslag (`Context.getExternalFilesDir("downloads")`, terugval `filesDir/downloads`).

### 16.2 Serverconfiguratie (`config.json` en `GET/PUT /admin/config`)

```json
{
  "server_name": "mediaserver-woonkamer",
  "media_roots": ["D:\\Media\\YouTube"],
  "onetok_roots": ["D:\\Media\\OneTok"],
  "cache_dir": "C:\\Users\\ruben\\AppData\\Local\\OneTube\\server\\cache",
  "scan_interval_minutes": 30,
  "max_concurrent_streams": 8,
  "generate_thumbnails": true,
  "live_watch_enabled": true,
  "prefetch_bytes": 6291456,
  "stream_chunk_bytes": 524288
}
```

| Veld | Type | Domein | Standaard bij eerste start |
|---|---|---|---|
| `server_name` | string | 1–63 tekens | Hostnaam van de machine |
| `media_roots` | array van string | 0–64 absolute paden, regels §10.2 | `[]` |
| `onetok_roots` | array van string | 0–64 absolute paden, regels §10.2 | `[]` |
| `cache_dir` | string | Absoluut pad, regels §10.2 | `{server-datamap}/cache` |
| `scan_interval_minutes` | integer | 0–1440 (0 = geen periodieke scan) | `30` |
| `max_concurrent_streams` | integer | 1–64 | `8` |
| `generate_thumbnails` | boolean | — | `true` |
| `live_watch_enabled` | boolean | — | `true` |
| `prefetch_bytes` | integer | 0–67108864 (0 = uit; max. 64 MiB) | `6291456` |
| `stream_chunk_bytes` | integer | 65536–4194304 (64 KiB – 4 MiB) | `524288` |

`config.json` wordt atomair geschreven (schrijven naar `config.json.tmp`, daarna hernoemen).

---

## 17. Bijlage: grenswaarden

| Grootheid | Waarde |
|---|---|
| HTTP-poort / UDP-discoverypoort | 8765 / 47821 |
| Maximale datagramgrootte discovery | 512 bytes |
| Discovery-ronde | Probes op 0, 400, 800 ms; luisteren tot 2000 ms |
| Herontdekking, minimale interval | 30 s |
| Connect-timeout / leestimeout API / leestimeout stream | 3000 / 15000 / 30000 ms |
| Pairing: verloop verzoek / token ophalen na goedkeuring | 300 s / 300 s |
| Pairing: polling-interval | 1000 ms |
| Pairing: limieten | 5 verzoeken/min per IP; 20 wachtend; status 2/s per verzoek |
| Discovery-rate-limit | 10 announces/s per bron-IP |
| Maximale request-body | 8 MiB |
| Catalogus `limit` | 1–2000, standaard 500 |
| Sync: rijen per push / per pagina | 5000 / 5000 |
| Cursor-geldigheid | 10 min |
| Klokcorrectie: maximale RTT | 2000 ms |
| Servergrens toekomstige tijdstempels | server_nu + 300000 ms |
| `watch_history`-mergevenster | 60000 ms |
| Tombstone- en catalogus-tombstone-bewaartermijn | 365 dagen (31536000000 ms) |
| Opschoningsjob | 60 s na start, daarna elke 24 uur |
| `suspect`-drempel | ≥ 10 varianten én ≥ 50% van de actieve varianten van een root |
| Thumbnail-generatie | Frame op 10% van de duur, max. 640 px breed, JPEG-kwaliteit 85 |
| `completed`-drempel / hervat-drempel | 95% van de duur / ≥ 5000 ms |
| Schrijfinterval kijkpositie | ≤ elke 10 s, plus bij pauze/stop/einde |
| Reacties per video | Top 100 hoofdreacties |
| Prefetch-buffer (standaard / domein) | 6291456 bytes (6 MiB) / 0–67108864 bytes |
| Stream-chunkgrootte (standaard / domein) | 524288 bytes (512 KiB) / 65536–4194304 bytes |
