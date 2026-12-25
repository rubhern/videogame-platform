# Spanish-developed games: IGDB coverage and initial corrections

- **Issue:** [#614](https://github.com/rubhern/videogame-platform/issues/614)
- **Measured:** 2026-12-25, on a temporary copy of the owner's local catalogue
- **Status:** point-in-time evidence. The corrections in this record are a proposal and
  none has been applied to a real catalogue.

This record backs [ADR-0055](../decisions/0055-classify-spanish-developed-games-from-studio-countries-and-editorial-evidence.md)
and gives the operator a first list of corrections to review.

## Method

The owner authorized about 100 read-only IGDB requests for this issue; 90 were used, below
three per second. They read the name and country of every company credited in the local
catalogue, and every game with a developer whose country is Spain (ISO 3166-1 numeric 724).
Local figures come from the implemented classification running on the copy. A game's year is
the year of its earliest release that was not cancelled, in the current publication.

## What IGDB states

| Measure | Result |
|---|---|
| Games in the local catalogue | 148,051 |
| Companies credited locally | 40,646, of which IGDB returned 40,645 |
| Companies with a country | 13,985 (34 %) |
| Companies located in Spain | 456, of which 425 developed a local game |
| Local games with at least one developer | 72,257 |
| Local games whose developers all lack a country | 40,984 |
| Works with a Spanish developer in all of IGDB | 1,775, of which 942 have a local reference |

The owner's earlier count is confirmed. Among the product types Gameómetro admits, IGDB
holds 171 games first released in 2026 with a Spanish developer (168 main games, two remakes
and one expanded game), 41 of them with Hypes.

The dominant limitation is the missing country. More than half of the games with a known
developer have no country at all, so an unknown origin says nothing about where a game was
made. Two further limits need judgement: IGDB credits conversion studios as developers, and
some stated countries are wrong.

## Acceptance sample

| Game | Developer | IGDB country | Result |
|---|---|---|---|
| Gothic 1 Remake | Alkimia Interactive | Spain | Automatic |
| Moonlighter 2: The Endless Vault | Digital Sun Games | Spain | Automatic |
| Denshattack! | Undercoders | Spain | Automatic |
| Crisol: Theater of Idols | Vermila Studios | Spain | Automatic |
| The Occultist | DALOAR | Spain | Automatic |
| Virtue and a Sledgehammer | Deconstructeam, Selkie Harbour | Spain, none | Automatic |
| Aeterna Lucis | Aeternum Game Studios | Spain | Automatic |
| The Dark Rites of Arkham | Postmodern Adventures | Spain | Automatic |
| Duskfade | Weird Beluga Studio | None | Studio correction proposed |
| Elementallis | Iván Ruiz Lozano | None | Studio correction proposed |
| Shadows of the Afterland | Aruma Studios | None | Studio correction proposed |
| Citadelum | Abylight Barcelona | None | Studio correction proposed |
| Super Woden: Rally Edge | ViJuDa | None | Studio correction proposed |
| Midnight Scenes: Among Graves | Octavi Navarro | None | Studio correction proposed |
| 007 First Light | IO Interactive | Denmark | Stays automatic, not Spanish |
| Wax Heads | Patattie Games | United Kingdom | Owner decision |
| Neva: Prologue | Nomada Studio | Spain | Not catalogued: DLC import policy |

## Proposed initial corrections

Apply them in **Interés editorial › Videojuegos españoles** following the
[operator procedure](../development/operations-runbook.md#spanish-games). Each row gives the
source to record. Sources were read on 2026-12-25.

### Studios

| Studio | Country | Local games | Evidence |
|---|---|---|---|
| Weird Beluga Studio | Spain | 2 | [DeVuego](https://www.devuego.es/en/fstudio/weird-beluga-studio/): a Spanish studio based in Madrid |
| Iván Ruiz Lozano | Spain | 1 | [DeVuego press kit](https://www.devuego.es/en/presskit/elementallis): Elementallis, by AnKae Games, Barcelona |
| Aruma Studios | Spain | 2 | [DeVuego](https://www.devuego.es/en/fstudio/aruma-studios): a studio from Galicia |
| Abylight Barcelona | Spain | 3 | [Abylight](https://abylight.com/game/citadelum/): developer of Citadelum, a studio in Barcelona |
| ViJuDa | Spain | 3 | [DeVuego press kit](https://www.devuego.es/bd/en/presskit/super-woden-rally-edge): based in Mos, Pontevedra |
| Octavi Navarro | Spain | 13 | [DeVuego](https://www.devuego.es/bd/en/fdeveloper/octavi-navarro) and [Xataka](https://www.xataka.com/videojuegos/completo-desconocido-a-trabajar-leyenda-videojuegos-solo-ano-historia-octavi-navarro-pixels-huh-ron-gilbert): born in Barcelona, works as White Blanket Games |
| No Brakes Games | Lithuania | 3 | [Studio page](https://nobrakesgames.com/about/): "Made in Vilnius", a Lithuanian company. It opened an office in Tenerife in 2019, after Human: Fall Flat was released. IGDB states Spain |

### Games

| Game | Decision | Reason and evidence |
|---|---|---|
| Spelunky | Exclude | BlitWorks made its console conversions; Mossmouth developed it. [BlitWorks](https://blitworks.com/legacy/) |
| de Blob | Exclude | BlitWorks made the 2017 conversion of Blue Tongue's 2008 game. [THQ Nordic](https://thqnordic.com/node/206) |
| Max: The Curse of Brotherhood | Exclude | Press Play developed it; Stage Clear Studios took part in the Switch version. [Gematsu](https://gematsu.com/2017/11/max-curse-brotherhood-coming-switch-december-21) |
| Wax Heads | Include, if the owner agrees | A two-person studio. Its [press kit](https://sky-ocean-f4f.notion.site/Wax-Heads-Press-Kit-ad12972edd9e423e9058dfe4774b3ac6), seen only as a search extract, places it in Madrid and Nottingham. Confirm it before deciding |

### Reviewed and left automatic

- **Spelunky 2** stays Spanish: BlitWorks states that it
  [co-developed it and did all the coding](https://blitworks.com/legacy/).
- **007 First Light** stays outside. IO Interactive is Danish. Its
  [Barcelona studio](https://ioi.dk/careers/news/2021/announcing-ioi-barcelona) supports
  the company's projects, and no source read states its share in this game.
- **Assassin's Creed III Remastered** stays Spanish: IGDB credits Ubisoft Barcelona alone,
  and a search extract of Ubisoft's store names it as the lead studio.
- **Metroid Dread** and **Metroid: Samus Returns** stay Spanish: MercurySteam co-developed both.

Conversion studios deserve a periodic look. BlitWorks, Stage Clear Studios and Ratalaika
Games explain most of the 59 games that share credit with a studio not known to be Spanish.

## Coverage before and after

The proposal, Wax Heads included, was rehearsed on the temporary copy. It adds 25 games and
removes six (Spelunky, de Blob, Max: The Curse of Brotherhood and the three games of
No Brakes Games).

| | Automatic | With the proposal |
|---|---|---|
| Games classified as Spanish | 940 | 959 |
| First released in 2026 | 168 | 174 |
| First released in 2026, with Hypes | 46 | 51 |
| Acceptance sample classified as Spanish | 8 of 17 | 15 of 17 |

| Year | Automatic | With the proposal | Year | Automatic | With the proposal |
|---|---|---|---|---|---|
| No date | 2 | 2 | 2016 | 19 | 18 |
| 2027 | 32 | 32 | 2015 | 5 | 5 |
| 2026 | 168 | 174 | 2014 | 7 | 7 |
| 2025 | 115 | 116 | 2013 | 2 | 1 |
| 2024 | 43 | 44 | 2012 | 5 | 4 |
| 2023 | 104 | 107 | 2011 | 2 | 2 |
| 2022 | 75 | 77 | 2009 | 1 | 1 |
| 2021 | 112 | 116 | 2008 | 1 | 0 |
| 2020 | 60 | 63 | 2001 | 1 | 1 |
| 2019 | 70 | 70 | 1996 | 1 | 1 |
| 2018 | 58 | 60 | 1992 | 1 | 1 |
| 2017 | 56 | 57 | | | |

Coverage before 2016 is thin because the local catalogue holds few older games. It says
nothing about the history of Spanish development.

## Rating samples for the Spanish TOPómetro

Of the automatic set, 147 games have a usable IGDB player score.

| Minimum ratings | 150 | 100 | 75 | 50 | 30 | 15 | 10 | 5 |
|---|---|---|---|---|---|---|---|---|
| Ranked games | 7 | 11 | 14 | 19 | 32 | 61 | 79 | 111 |

The general default of 50 ranks 19 games. With the proposal it ranks 17, and 30 ranks 29.
No Spanish game first released in 2026 reaches 50 ratings yet, so the current-year ranking
is empty. A minimum of 30 for the Spanish ranking is the recommendation. It is a product
setting that starts at the general default, and the owner decides when to change it.

## First real synchronization

On 2026-12-25 the owner ran an ordinary synchronization on the real local catalogue with this
version. It left no studio pending and classified 940 games, the figure measured on the copy.

With the owner's general editorial weight at its maximum, the general lists scored three Spanish
games in all: two in the lists of 2027 and one in a monthly list of 2026. In 2026, 120 of the 169
Spanish games had some provider signal. That is why the section orders by its own annual list and
then by provider interest (`ATT-009`).

## Read cost

Measured on the same copy with the proposal applied and warm caches. Each scoped read was cheaper
than its general one, because the projection narrows the candidates first. The slowest scoped plan
took 72 ms in PostgreSQL. It started from the projection's 959 rows and probed
`platform_game_presentation` by key. No plan read the whole catalogue.

| Read | All games | Spanish games |
|---|---|---|
| Destacados of the current year | 310 ms | 34 ms |
| Próximos destacados | 96 ms | 20 ms |
| Lanzamientos of one year | 214 ms | 66 ms |
| Catálogo, first page | 474 ms | 74 ms |
| TOPómetro, IGDB players | 22 ms | 16 ms |

The largest write is the correction of a studio. The largest studio seen has 150 games, and the
catch-up of 40,646 countries took 2.5 s of database work.

These times predate [ADR-0056](../decisions/0056-store-release-attention-on-one-catalogue-wide-scale.md),
which changed Explorar catálogo. The Spanish catalogue was measured again on that version with 100,000
synthetic games, 667 of them Spanish. By interest, by title and with a genre, it took between 9 and 25 ms
in PostgreSQL, for one platform and for all of them. Every plan started from the 667 classified
games.
