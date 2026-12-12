# Oefenfilms

De filmpjes bij de beweegoefeningen van Power Booster: een figuur die de oefening voordoet, steeds opnieuw. Ze zijn
hier zelf gemaakt, zonder beelden van anderen: een klein programma tekent een figuur uit afgeronde kegels
(hoofd, romp, armen, benen, schoenen) en simpele grijze spullen (stoel, bureau, muur, trap), belicht hem zacht en
schrijft per oefening een bewegende WebP.

Er is er één voor elke beweegoefening in `planner/src/main/resources/exercises/nl.json` (62): niet voor ademhaling en
ogen, en niet voor de kinderspelletjes.

## Waar ze terechtkomen

| Bestand | Waar | Waarvoor |
|---|---|---|
| `<id>.webp` | in de app (`app/src/main/assets/oefenfilms/`) | het oefenscherm, op een donker podium, 480 × 540, 20 beelden per seconde |
| `<id>-still.webp` | in de app | als animaties op de telefoon uit staan (Toegankelijkheid), of op Android 8 |
| `<id>-wide.webp` | in de app | onder de herinnering (2 : 1) |
| `<id>-tep.webp` | GitHub-release `oefenfilms-1`, als `<id>.webp` | Tep, zonder achtergrond; Tep haalt hem één keer op via wifi |

## Maken

Nodig: Python 3.11 of nieuwer met `pip install -r requirements.txt`, en `ffmpeg` met libwebp.

```bash
python3 anim.py                 # alle 62 (een paar uur), of: python3 anim.py rups bruggetje
python3 anim.py --collect       # in de app zetten, en Tep's versies in release/
python3 anim.py --tep rups      # alleen Tep's versie, meteen in release/rups.webp
```

De release voor Tep maakt GitHub zelf (`.github/workflows/android.yml`): staat de tag uit `Films.RELEASE` nog niet
als release op GitHub, dan maakt de bouwstraat na een wijziging op de standaardbranch alle filmpjes voor Tep
naast elkaar (`--tep`, één taak per oefening, samen zo'n 20 minuten) en zet ze in die pre-release. In een pull
request maakt hij er één, als controle dat het nog werkt.

Om een houding te bekijken zonder alles te renderen: `python3 preview.py <id> 0 1.2 2.5` (een paar momenten naast
elkaar in `test/<id>.png`) of `python3 sheet.py test/vel.png rups:0,1.6 bruggetje:0,1.8` (meer oefeningen onder
elkaar).

Een nieuwe set voor Tep krijgt een nieuwe tag (`oefenfilms-2`): zet die in `Films.RELEASE` in de app, dan maakt de
bouwstraat die release, haalt Tep de nieuwe op en blijven de oude niet hangen. De release is een *pre-release*, zodat de update-knop van de app hem
niet voor een nieuwe versie aanziet.

## Hoe het werkt

- `render.py`: de figuur, de spullen en de tekenaar. Armen en benen gaan met hoeken of met twee-botten-IK naar een
  doel (een hand op een knie, een voet plat op de grond). De beelden worden met numba gestraald: zachte schaduwen,
  omgevingsschaduw, een hoofd-, vul- en randlicht en een verlichte vloer. Elk beeld geeft kleur, dekking en hoe
  donker de vloer is, zodat het op het podium kan of zonder achtergrond.
- `oefeningen.py`: per oefening de houdingen in de tijd (`keyed`: houdingen op tijdstippen, zacht ertussen; wat een
  houding niet noemt staat in rust), de camera, de spullen en het moment voor de stilstaande versie. Oefeningen per
  kant doen eerst de ene kant en dan de andere; bij het bureau draait de figuur zich om.
- `anim.py`: rendert, met elk gelijk beeld maar één keer (bij het vasthouden), en maakt de WebP's en een GIF.
