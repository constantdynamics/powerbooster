# Koppeling met Tep (`pblan/v1`)

Power Booster praat zonder server met Tep: de telefoon stuurt zijn dag rechtstreeks naar de tablet, binnen
het eigen wifi-netwerk. De inhoud is net zo eind-tot-eind versleuteld als hierboven; het netwerk ziet alleen
een ruimte-label, een volgnummer en onleesbare blobs.

Code: `app/src/main/java/nl/constantdynamics/powerbooster/tablet/`. `PbLan.kt` en `Wire.kt` zijn, op de
package-naam na, gelijk aan die in `sync/lan/` van de [Tep-repo](https://github.com/constantdynamics/tep), en
beide hebben dezelfde testwaarden (onderaan). Het origineel van deze tekst staat in Tep's `docs/PROTOCOL.md` §9.

## Sleutels en koppelen

```
M     = 32 willekeurige bytes, base64url zonder opvulling (43 tekens), gemaakt door de telefoon
salt  = utf8("powerbooster/lan/v1")
room  = base64url(HKDF-SHA-256(M, salt, info = "room", 9 bytes))       → 12 tekens, mag over het netwerk
enc   = AES-256-GCM-sleutel uit HKDF-SHA-256(M, salt, info = "data", 32 bytes)
```

De QR-code (Power Booster: Instellingen → Tablet (Tep) → Koppel met Tep → Toon QR-code):

```
tep://koppel?v=1&app=powerbooster&m=<M>
```

Er is geen ruimte-id (`s`): de telefoon maakt geen ruimte op een server aan. Net als bij de andere apps van
Tep: pas tonen na een tik, na 2 minuten weer weg, en "Laat alleen je eigen tablet deze code scannen". Na het
scannen start Tep een kleine HTTP-server en meldt zich in het netwerk aan.

## Vinden en verbinden

- Tep luistert op poort **47474** (bezet: een vrije poort) en registreert de NSD/mDNS-dienst `_tep._tcp.`
  met de naam `Tep`, alleen zolang Power Booster gekoppeld is.
- De telefoon probeert achter elkaar: het laatste adres dat werkte, een zelf ingetypt adres (Tep toont het in
  zijn instellingen bij Power Booster), en daarna wat NSD binnen 4 seconden vindt (IPv4 eerst).
- Eén aanroep: `POST http://<host>:<poort>/powerbooster/v1/sync`, `Content-Type: application/json`, hooguit
  512 kB. Andere methodes krijgen 405, andere paden 404.

## Envelop

```
AAD   = utf8("pblan/v1|" + richting + "|" + room + "|" + seq)          richting = "req" of "res"
blob  = "1." + base64url(iv(12) ‖ ciphertext ‖ tag(16))
```

Verzoek van de telefoon:

```json
{"v":1,"room":"MqJFgyuhV13R","seq":8,"blob":"1.…"}
```

Antwoorden van Tep:

| Status | Inhoud | Betekenis |
|---|---|---|
| 200 | `{"v":1,"blob":"1.…"}` | gelukt; de blob is verzegeld met `res` en hetzelfde `seq` |
| 404 | `{"v":1,"error":"unknown-room"}` | Tep kent deze koppeling niet (opnieuw de QR-code scannen) |
| 409 | `{"v":1,"error":"replay","last":12}` | `seq` was niet hoger dan het laatst geaccepteerde nummer |
| 400 | `{"v":1,"error":"bad"}` | onleesbaar, of de blob gaat niet open |

`seq` loopt per koppeling op. De telefoon bewaart het volgende nummer vóór het versturen. Tep controleert het
nummer pas nadat de blob openging, zodat een vreemde de teller niet kan uitlezen of verschuiven. Krijgt de
telefoon een 409 (bijvoorbeeld na het terugzetten van een back-up), dan gaat hij verder vanaf `last + 1` en
probeert het één keer opnieuw.

## Inhoud

Verzoek (`req`), de dag zoals de telefoon hem toont, met alle teksten al in het Nederlands:

```json
{
  "sentAt": 1765185000000,
  "acked": ["a1"],
  "day": {
    "date": "2026-12-08", "title": "Dinsdag 8 december", "dayType": "Thuisdag",
    "wake": "2026-12-08T07:00", "bed": "2026-12-08T23:00", "lead": 5, "grace": 20, "checkedIn": true,
    "moments": [{
      "id": "move-1", "kind": "movement", "icon": "person-simple-run", "title": "Schouders los",
      "sub": "2 minuten · 10 keer", "why": "Na een uur zitten…", "time": "2026-12-08T10:30",
      "end": "2026-12-08T10:32", "status": "open", "steps": ["Ga rechtop staan…"],
      "choices": [{"id": "walk5", "title": "5 minuten lopen", "sub": "Telt als beweging", "icon": "person-simple-walk"}]
    }],
    "progress": [{"kind": "water", "label": "Water", "done": 600, "target": 2000, "unit": "ml"}],
    "week": 64
  }
}
```

- `kind`: `coffee`, `water`, `tea`, `movement` of `walk`. `icon`: een Phosphor-naam. `status`: `open`, `done`,
  `skipped` of `missed`. Tijden zijn lokale datum-tijden zonder zone.
- `lead`: zoveel minuten vóór een moment telt het als "nu"; `grace`: zoveel minuten erna schuift een gemist
  moment op. Tep zet een moment in die periode naar voren (tot het is afgevinkt).
- `choices` staan alleen bij de eerstvolgende open momenten.
- `film` (vanaf 1.5.0): bij een open beweegmoment waarvan de oefening een filmpje heeft, waar Tep het vindt:
  `https://github.com/constantdynamics/powerbooster/releases/download/oefenfilms-1/<oefening>.webp`. Een bewegende
  WebP zonder achtergrond, 480 × 540, 20 beelden per seconde. Tep (vanaf 1.16.0) haalt alleen adressen onder
  `…/powerbooster/releases/download/` op, één keer en alleen op wifi, en bewaart ze. Een nieuwe set filmpjes krijgt
  een nieuwe tag, dus een nieuw adres (`Films.RELEASE`). Zonder dit veld toont Tep gewoon geen filmpje.

Antwoord (`res`), wat er op de tablet is aangetikt en wat de telefoon nog niet heeft bevestigd:

```json
{"actions":[{"id":"a2","type":"done","momentId":"coffee-1","date":"2026-12-08","at":1765185300000}],"tep":"1.6.0"}
```

| `type` | Extra veld | Op de telefoon |
|---|---|---|
| `done` | | afvinken (als het moment nog open is) |
| `undo` | | afvinken terugdraaien (als het moment gedaan is) |
| `later` | `minutes` (1–240) | het moment zoveel minuten opschuiven |
| `choose` | `choiceId` | het alternatief doen en afvinken; onbekende keuze = gewoon afvinken |
| `wake` | `time` (`"HH:mm"`), `momentId` = `"wake"` | de dag begon om die tijd (sinds Tep 1.8.0); wat gedaan of zelf verplaatst is blijft staan, de rest schuift mee. Een tijd in de toekomst negeert de telefoon |

Een actie voor een andere `date` of een onbekend moment negeert de telefoon (maar bevestigt hem wel). De
telefoon onthoudt de laatste 100 toegepaste `id`'s en stuurt ze steeds mee in `acked`; Tep gooit die uit
zijn wachtrij. Zo wordt elke tik precies één keer toegepast, ook als een antwoord onderweg zoekraakt.
Tep toont een tik meteen zelf (optimistisch) tot de volgende dag van de telefoon binnenkomt.

## Wanneer de telefoon synct

Na elke wijziging in het plan (binnen een seconde), elke minuut zolang Power Booster open is, vlak voor elke
herinnering, en verder elk kwartier op de achtergrond. Zolang er een moment "nu" is (vanaf Power Booster 1.4.0):
elke 10 seconden met het scherm aan, elke minuut met het scherm uit (een slapende telefoon kan langer wachten)
en elke 3 minuten buiten wifi. Die snelle rondes proberen alleen het adres dat het laatst werkte; zoeken in het
netwerk doen de andere. Een tik op de tablet staat dus binnen een paar seconden op de telefoon zolang het scherm
aan is. Een herinnering voor wat daarna gedaan, overgeslagen of verschoven is, verdwijnt zonder geluid; een
herinnering voor meerdere momenten houdt de rest.

## Testwaarden

```
M        = AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8          (bytes 0..31)
room     = MqJFgyuhV13R
iv       = 000102030405060708090a0b
req, seq 7, P = {"sentAt":1765185000000,"acked":["a1"]}
blob     = 1.AAECAwQFBgcICQoLlbYgcaW1EmN2UrAVVvsQrQ4Y2a_clfz9t5DIr1UyJD98kwuFfFN8IJhSr3rDC91aZYxxwR2aOA
res, seq 7, blob = 1.AAECAwQFBgcICQoLlbYyd7-oPHknSrt5G-xI8RkSy_7eh-Dz4YjboRJsJGFI3w-Wcixsz0cqDMlo72h1Qxpw2JFicZQ22ukhboUmqSX1WSvNEu-aWOeW5HalGqVRYjwNJr8EAJOLeWKdBBtiUQ
         → {"actions":[{"id":"a2","type":"done","momentId":"coffee-1","date":"2026-12-08"}]}
```
