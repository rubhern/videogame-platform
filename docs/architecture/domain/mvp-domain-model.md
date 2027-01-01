# Learning MVP domain model

- **Status:** Approved
- **Owner:** Ruben Hernandez
- **Scope:** Provider-independent conceptual model; not Java, SQL, HTTP, or UI

## Boundaries and concepts

`Catalogue and Releases` owns the bounded catalogue, games, aliases, covers,
commercial releases, platform/region taxonomy, external references, external player
scores, provenance, verification, review, and freshness, and, post-MVP (#295), each
user's preferred platforms over that taxonomy. `Ratings` owns personal rating
lifecycle, including the platforms a rating names (#359), eligibility, and aggregate
calculation. Identity supplies only authenticated
`UserId`; provider credentials, sessions, and accounts are outside the domain.

| Concept | Meaning |
|---|---|
| `Game` / `GameId` | Accepted product work and provider-independent identity |
| `GameAlias` | Localized/alternative/historical/product-curated title resolving to one game |
| `CoverReference` | Approved `provider_cdn_reference` or product-owned fallback with provenance, alt text, usage status, and check time |
| `Release` / `ReleaseId` | One coherent commercial game + platform + region + date + status tuple. Persisted status is provider evidence (`announced` for no negative signal, `delayed`, `cancelled`, or explicit `released`); `scheduled`/`released` for a known date are derived per request from the date and the trusted evaluation date |
| `Availability` | Subscription/promotion access; defined only to prevent confusion with `Release` |
| `ReleaseStage` | Semantic type of a release date: Full Release, Early Access, Advance Access, Beta, Alpha, or Unknown. Distinct from lifecycle status, work category, and edition; never inferred from dates. |
| `ReleaseDate` | Closed day, month, quarter, year, or unknown value; precision is never invented |
| `ExternalReference` | Typed provider/entity/provider-ID link; never product identity |
| Popularity signal | One game's current provider-observed attention (IGDB Hypes, Want to Play and Visits, and a derived product's parent signals) with its source and acquisition time; with editorial anticipation it ranks release attention, never measures quality |
| Editorial anticipation list | An operator-loaded list for one period of at most 92 days (up to 50 games) or a calendar year (up to 25 games), scoring catalogued games from 1 to 100 as anticipated launches; a year may also have one list of Spanish-developed games (`ATT-009`); obtained from a versioned prompt, never typed into the product by a visitor |
| External player score | One source's own player mean of a game on its declared 0–100 scale with the positive count of that source's ratings (currently IGDB players), attributed to the source's page of the work, with its last successful check and last change; external sentiment, never a Gameómetro rating |
| Featured releases | The automatic selection for a week, month or the current year: its qualifying-release games ranked by popularity signal, the first being the period's featured release |
| Featured media | Context-selected hero and card landscape images and an optional secondary-card logo, kept as approved CDN references, never binaries |
| Game details | A game's summary, the companies credited as its developers and publishers, its genres and its game modes; current provider-acquired state that may be empty |
| `Company` | A product entity credited with developing or publishing games; one company may hold both roles for one game |
| Country evidence | The country a provider reports for a `Company`, or the operator's correction of it. The correction is the effective one while it exists |
| Spanish-developed game | A game that at least one credited developer from Spain made, or that the operator decided to include (#614); the rules are `ORI-001`–`ORI-005` |
| `Genre` / `GameMode` | Product taxonomy classifying a game's style and ways to play, acquired like platform taxonomy |
| Verification / review / freshness | Independent evidence, ambiguity, and time-policy states; freshness is internal operational evidence of the last committed provider check, never a player-facing state |
| Library entry | One private game-level record for one authenticated UserId and GameId, in exactly one state: wished, backlog, playing, completed or abandoned. Only wished is open before the game has a released release. The wishlist is its wished entries. Catalogue also projects which games each user has rated, so Mis juegos can count and complete the rated games without an entry. See [ADR-0050](../../decisions/0050-store-private-game-wishes-in-the-catalogue.md) and [ADR-0051](../../decisions/0051-keep-one-exclusive-personal-state-per-library-entry.md). |
| Preferred platforms | One `UserId`'s chosen set of taxonomy platforms that release discovery may apply as an explicit filter, plus whether that user has ever made the choice; never a recommendation, an ownership claim or an inference |
| `Rating` | One active rating identified by `UserId + GameId`: a direct integer 1–10, or, post-MVP (#359), the integer scores its user gave the platforms they played on; either way one contribution to the community |
| Played platform | Post-MVP (#359): a taxonomy platform a user declares having played a rated game on, optionally with that user's own integer 1–10 score there; personal experience of the rating, never an ownership claim or an inference |
| Contribution | A rating's one community vote: its direct value, or the arithmetic mean of its scored platforms, kept unrounded |
| Review | Post-MVP (#541): one player's plain text about one game, identified for the public by its own ID, with the text visitors read and at most one later text that waits or was refused; never part of a rating or a statistic |
| `RatingStatistics` | Unweighted mean of one contribution per rating, the count of ratings, a 1–10 distribution of contributions and, post-MVP (#359), each platform's own reading |

A provider result becomes a `Game` only when it satisfies the explicit import policy;
anything else stays outside the domain. Every visible game resolves to an approved
cover or fallback. Provider cover binaries are never copied, proxied, persisted,
committed, or redistributed.

Release stage is normalized independently of lifecycle. Existing Unknown evidence can
be enriched; missing or unsupported new evidence never erases an established stage.
Conflicting verified stage evidence follows the existing preservation rule. A complete valid
provider Game aggregate defines its current provider-owned release set: missing typed
references are removed atomically with reconciliation. Failed/incomplete/invalid evidence
preserves the entire Game, and curated, official, unreferenced or other-provider evidence
is outside that removal boundary. The product stores current serving state, not a historical
provider ledger. No release
is merged or deleted because it has the same platform, region, or stage as another; the only
same-tuple normalization is `REL-014`.

For provider-only evidence, review is recomputed on every reconciliation from current
uncertainty: an Unknown date or a conflict with the accepted platform/region reference or
known stage requires review. A coherent known date (including approximate precision) does
not, even after a date change or a previous review requirement. Cancellation and delay are
explicit lifecycle evidence; they do not independently imply ambiguity. Review has no
success-count threshold and is not an absorbing state. Verified evidence retains its accepted
review state, and conflicting provider updates are withheld. Missing stage continues to
preserve an established stage; Unknown stage alone does not make a known date uncertain.

## Rating policies

A game is globally eligible when at least one release has effectively occurred and is
neither cancelled, delayed, nor pending review. For a known date, occurrence is derived
from the release date and the trusted evaluation date, not from a provider status
transition: it starts on the exact day and after the represented month/quarter/year
ends. A known date may use `provider_only` or `verified` evidence. An unknown date has
no temporal threshold, so it proves eligibility only through explicit `verified`
`released` evidence. Because occurrence is derived, the passage of time never depends on
catalogue synchronization. Freshness alone does not revoke a historical release fact.
Release stage does not participate in this accepted eligibility policy; a future change
requires a separate product decision. Create/update re-evaluate eligibility; the owner may always delete an existing rating.

Eligibility reasons are `ELIGIBLE_RELEASE_FOUND`, `NO_COMMERCIAL_RELEASE`,
`RELEASE_NOT_OCCURRED`, `RELEASE_CANCELLED`, `RELEASE_DATE_UNCERTAIN`, and
`RELEASE_REVIEW_REQUIRED`. Evaluation uses an explicit application-provided date in
`Europe/Madrid`.

When several releases have different blockers, any eligible release wins. Otherwise
report review required before uncertain date, then release not occurred; report
cancelled only when all releases are cancelled. An empty release set reports no
commercial release. This makes the reason independent of tuple ordering.

Statistics use only active ratings. Count equals the distribution sum; count zero has
no numeric mean; exposed mean is half-up to one decimal. Spanish presentation changes
the decimal separator, not the numeric contract.

Post-MVP (#359, [ADR-0031](../../decisions/0031-count-one-community-vote-per-rating-across-platforms.md)):
a rating has exactly one score source. With a direct value, that value is its
contribution and any played platforms only describe the experience; once a platform
carries a score, the contribution is the arithmetic mean of the scored platforms and there
is no direct value. Each user therefore casts one vote however many platforms they score.
The community mean averages unrounded contributions; each rating sits in exactly one
distribution bucket, its contribution rounded half up to the nearest integer, so a
platform-derived 8.5 counts as 9 while the mean keeps 8.5. A platform's own reading is the
mean of the explicit scores users gave that platform and how many users gave one; a user
counts at most once per platform and may count on several, so platform counts never add
up to voters. Transitions are explicit: a command names the direct value whenever no
platform is left scored, a direct value never silently replaces platform scores, and no
previous direct value is kept to be restored later. A newly named platform must be one of
the game's current release platforms; one already on the rating stays valid whatever
later evidence holds. Existing ratings are direct ratings without platforms; none is
inferred from preferences, devices or releases.

## Canonical invariant register

Downstream documents may reference these IDs but must not redefine them.

| ID | Rule |
|---|---|
| `CAT-001` | Every domain game is an accepted catalogue member with product-owned identity. |
| `CAT-002` | A provider result becomes a game only through the explicit import policy. |
| `CAT-003` | Provider failure/miss never removes or degrades a supported game automatically. |
| `CAT-004` | Importing a work creates its identity, external reference, snapshot, releases, and cover as one accepted state. |
| `CAT-005` | Import is idempotent: one provider reference resolves to at most one game, on any retry. |
| `CAT-006` | A provider work type the product does not model is deferred, not imported and not a failure. A port or an expanded game is modelled: it is a Game of its own, with no relationship to its parent work. |
| `CAT-007` | Platform and region taxonomy is acquired from accepted releases: a provider entity is resolved through a typed external reference, reusing the known product entity or creating it as accepted state, never merged by name/slug ([ADR-0020](../../decisions/0020-acquire-platform-and-region-taxonomy-from-releases.md)). |
| `CAT-008` | A region's display label is catalogue-owned presentation, set when the region is first acquired: the approved Spanish label for its provider descriptor, otherwise a readable form of that descriptor, never a raw technical token. A label never identifies, merges, filters, or resolves a region, and a provider rename does not change it. |
| `CAT-009` | Game details are acquired with the Game through typed external references, never merged by name, and are never invented: a missing value stays absent. A valid provider answer replaces the provider-owned details as a whole; an invalid answer or failed Game preserves the last valid details; product editorial and other-source summaries are outside synchronization ownership. |
| `CAT-010` | Spanish summaries are derived product content with separate original provenance. Curated taxonomy labels are associated with stable references and survive source renames. Machine-derived content is reusable for an unchanged normalized source; failure preserves the source and last valid Spanish content and never makes catalogue serving depend on inference. |
| `GAME-001` | Every game uses a provider-independent `GameId`. |
| `GAME-002` | Canonical title is non-blank. |
| `GAME-003` | Slug is navigation, not identity. |
| `GAME-004` | An alias resolves to one game and does not create identity. |
| `GAME-005` | Spanish aliases/editorial content retain product ownership/provenance. |
| `GAME-006` | Every visible game resolves to an approved primary cover. |
| `GAME-007` | Primary cover is an approved provider reference or product fallback. |
| `GAME-008` | Provider cover references retain provenance and usage status. |
| `GAME-009` | An invalid or unavailable provider cover is never displayed; the fallback is used instead. |
| `GAME-010` | Provider covers are references; binaries are not product-stored. |
| `GAME-011` | Provider covers use only the allowlisted documented image host. |
| `GAME-012` | A provider cover carries attribution and source path, shown on the game page every displayed cover links to. |
| `GAME-013` | Cover references contain no credential/token/authenticated URL. |
| `GAME-014` | Cover failure selects fallback without hiding the game. |
| `GAME-015` | Approval is scoped to usage/release mode and asserts no ownership; it is not a per-image human review. |
| `GAME-018` | A valid provider cover may replace an existing one automatically; an invalid one never does. |
| `GAME-016` | Only an approved alias is discoverable; pending/rejected aliases are not. |
| `GAME-017` | Comparable search text is derived; the stored display title is never rewritten. |
| `REL-001` | A release belongs to exactly one game. |
| `REL-002` | A release has one platform and one region or explicit unknown. |
| `REL-003` | Date value and precision form one valid closed variant. |
| `REL-004` | Presentation never exceeds known date precision. |
| `REL-005` | Separate provider records are never merged silently. |
| `REL-006` | Availability is never a commercial release. |
| `REL-007` | Cancelled releases never prove rating eligibility. |
| `REL-008` | Provider releases retain provenance, timestamps, verification, and review. |
| `REL-009` | Unknown release information remains explicit. |
| `REL-010` | Verification, review, and freshness remain independent. |
| `REL-011` | Time policies receive explicit time/zone, never host defaults. |
| `REL-012` | Whether a release with a known date has happened or is still expected, in discovery and for rating occurrence, derives from the effective release date and the trusted evaluation date; provider status is evidence, never the clock. Synchronization refreshes evidence and never advances time. |
| `REL-013` | A presentation context shows at most one release per platform, chosen by one explicit lifecycle/stage/evidence precedence; every other current release stays stored, unmerged and reachable; removal of obsolete provider-owned references belongs to synchronization, not presentation, and no uniqueness rule limits releases per game and platform. |
| `REL-014` | Within one complete provider Game aggregate, provider references sharing one release tuple are one Release only when exactly one of them has a known stage and every other has none and is unverified: the staged reference is kept and the stage-less restatements are redundant evidence, neither stored nor present. Any other shared tuple is a conflict that rejects the aggregate and preserves its last valid state; an Unknown stage alone never proves duplication. |
| `EXT-001` | Provider ID is a reference, never internal identity, slug, or matching key. |
| `EXT-002` | Provider taxonomy does not become the public product contract. |
| `EXT-003` | Provider failure preserves last valid local data. |
| `EXT-004` | A typed external reference maps to at most one internal concept. |
| `POP-001` | A popularity signal is provider-observed attention: it never states quality, a rating or an award, and its value is not product presentation. Release attention may add the operator's editorial anticipation (`ATT-004`), never a quality judgement. |
| `POP-002` | A popularity signal is never invented: a game without one is not ranked and remains a normal catalogue and discovery member. |
| `POP-003` | A valid provider answer records a game's positive signal, or clears it when the provider states zero attention, with that game's accepted state; a game the answer does not mention, an unavailable or invalid answer, or a failed game preserves the last valid signal. |
| `XSC-001` | An external player score belongs to one internal `GameId`, one approved source and one kind, and is never transferred between games, including an original and its remake. Provider identity stays in the external reference. |
| `XSC-002` | A usable score has a value inside its declared 0–100 scale and a positive rating count, including one rating; it is kept without truncation and is never invented, estimated, derived from critics, combined with another population or mixed into the Gameómetro aggregate. |
| `XSC-003` | A complete valid provider answer without a score, or with zero ratings, clears the usable score and still records the check. A partial, out-of-range, malformed, unattributed or failed answer preserves the last valid score and does not advance its last successful check. A game never checked has no score state at all, which differs from a check that found none. |
| `XSC-004` | An unchanged re-check advances only the last successful check, never the last change; neither time is the provider's own score update time. Age alone never invalidates, expires or hides a score, and no minimum rating count applies. |
| `FEAT-001` | A featured candidate for a period (an ISO week, calendar month or the current calendar year) is a game the release explorer lists for that period by default, with release attention (`ATT-006`), which only a launch in the period gives (`ATT-007`). A port, a remake, an edition or a new platform release counts, whatever the game's first release; early access, advance access, betas and alphas never feature, though the explorer lists them. Month, quarter and year dates qualify only after their last day. A year-only date therefore never qualifies for the current year. Unknown dates and cancelled evidence never qualify. Missing evidence never becomes eligibility. |
| `FEAT-002` | Weekly and monthly Destacados rank their candidates by the general order of `ATT-005`. Current-year Destacados follows `ATT-008`, and reads restricted to Spanish-developed games follow `ATT-009`. Ties follow release date order, title and unique `GameId`. Games with neither signal are excluded. The limit is six distinct games. |
| `FEAT-003` | The hero sets the title itself, so hero media prefer high-quality artwork without a provider-declared title, then high-quality screenshot, then high-quality title artwork, then the same three among the other accepted landscape media. Accepted media are opaque, still, at least 640×360 and between 3:2 and 16:5, and never artwork the provider labels as a cover, a game logo or an icon; high quality for the hero means covering a 1280×480 frame. Within each hero step prefer less crop to the 8:3 hero frame, then larger pixel area, then stable image reference ASC. Secondary cards select across both media types: the same accepted gate plus at least 80% retained area at 16:9.4; order by least crop, largest usable pixel area capped at 1280×720, provider-declared title key art before screenshot before ordinary artwork on equal suitability, then stable reference ASC. The provider adapter normalizes the optional image-type label: title key art into a boolean, covers, logos and icons out of the candidates; missing/unknown labels receive no preference. Without a suitable image the hero uses the designed product fallback, which its cover may only light; a card uses an intentional cover treatment, then product fallback. A portrait cover is never distorted to landscape. |
| `FEAT-004` | The hero always renders the canonical title as product-owned text. The first transparent, still logo of at least 160×40 may decorate a secondary screenshot card only. Synchronization stores separate hero and card selections and optional card logo; newer valid evidence replaces each slot independently, while missing, invalid or unavailable media preserve last valid evidence. Reads reject unsuitable legacy selections and use the designed fallback until synchronization replaces them. |
| `FEAT-005` | Destacados indie applies the local `indie` genre before computing attention, within the period candidate set from `FEAT-001` and any selected platforms. This local label comes from IGDB's Indie genre (external ID 32) and is a discovery classification. Studio ownership and publishing independence are unverified. A game without the label is excluded. The order and six-game bound follow `FEAT-002`. |
| `ATT-001` | Provider interest (`attention-v1`, ADR-0041) is the weighted mean of three signals, Hypes, Want to Play and Visits, each scaled as `ln(1 + x) / ln(1 + max)`; Want to Play and Visits are provider shares read per million. General reads scale against the strongest signal of the whole catalogue (`ATT-010`). Reads of Spanish-developed games (`ATT-009`) scale against the strongest candidate of the same set. The weights are operator product settings (ADR-0042), equal by default, and at least one is positive. |
| `ATT-002` | A remake, remaster, port or expanded game takes, per signal, the greater of its own value and a share of its parent product's (half by default, an operator setting); no other product type borrows a signal. |
| `ATT-003` | A launch release (`ATT-007`) is a re-release when another launch of its game, neither cancelled nor delayed, ended before the calendar month it starts in: it keeps a share of each of its own signals (half by default, an operator setting) and borrows none. A launch staggered over platforms or regions within one month is one launch. `ATT-008` and `ATT-009` compare with the start of their own range instead. An earlier early access, advance access, beta or alpha never makes a re-release. |
| `ATT-004` | A release takes the 1–100 score of its game in the general annual editorial list of its year, unless it is a re-release (`ATT-003`); and the score in the period editorial list overlapping its dates. Period lists never overlap one another, and one general annual list covers each calendar year, beside the Spanish one of `ATT-009`; loading a list for the same range and section replaces it whole, and an entry never names a game outside the catalogue. |
| `ATT-005` | One order serves every general read, whatever its dates (ADR-0057): games with an annual score first, by that score; then games with a period score, by that one; then the others by provider interest, which also breaks ties inside the first two groups. A game counts by its strongest launch release in the range. Then follows the explorer's date order ending in unique `GameId`. |
| `ATT-006` | A missing signal adds nothing and is never stored as zero. A game with no signal and no editorial score has no attention: an attention order lists it after every game with attention, and Destacados and Próximos destacados never rank it. |
| `ATT-007` | Only a launch draws attention: a release whose stage is a full release or unknown. A game whose releases in the range are all early access, advance access, beta or alpha has no attention in any attention order (Destacados, Explorar's `Interés`, the calendar's day preview, Próximos destacados), and the calendar counts such releases without letting them colour the day. |
| `ATT-008` | Current-year Destacados and Más esperados use only the list for their selected calendar year. When present, only qualifying games it scores rank, by that score and then by provider interest; a launch before that year cancels the score. Without that list, provider interest alone ranks the year. Period scores never contribute. Apply platform and Indie filters where supported before ranking and limiting to six and fifteen games respectively. Neither selection fills gaps with unlisted games. Every other general view retains every candidate. |
| `ATT-009` | Every read restricted to Spanish-developed games (`ORI-001`) ranks attention by its own rule (#614, owner decision, 2026-12-25). Games scored by the annual list of Spanish games for the year come first, in the order of that score; the others follow by the provider block of `ATT-001`–`ATT-003` alone. While a year has no Spanish list, the scores of its general annual list stand in. Period lists never apply, and an earlier launch cancels the score as in `ATT-004`. A list never leaves a qualifying game out, and an entry whose game is not classified as Spanish counts only once it is. A Spanish list never changes a general read. |
| `ATT-010` | The attention of each launch release is computed ahead of the reads from local data, on one scale for the whole catalogue, and stored (ADR-0056, ADR-0057). A read of a date range looks up the releases in it; Explorar catálogo uses the game's presented release (`PCAT-002`). A filter never changes a stored value. Reads restricted to Spanish-developed games do not use it and follow `ATT-009`. A changed signal, editorial list or operator weight reaches the order shortly afterwards, and while a new scale is being applied some games may still follow the previous one. |
| `ATT-011` | A day of the calendar has an expectation level from 1 to 5 (ADR-0060). A launching game's expectation, 0–100, is the greater of 1.25 times its stored provider interest and its annual score or, without one, four fifths of its period score, capped at 100; other releases have none. The operator's four thresholds (25, 45, 65 and 90 by default) are the lowest expectation of levels 2 to 5. The day takes the level of its most anticipated game; three or more games on that level raise a day from level 3 or 4 by one. A game's expectation never depends on its day or on a filter, and quantity never raises levels 1 and 2. A period of several days takes the highest level of its days. The level never orders games. |
| `RNK-001` | A player-score ranking orders the games of exactly one source by that source's own usable score (`XSC-002`, or the community mean of `AGG-004`); sources, critics and combined scores are never blended, and a game without a usable score is not ranked rather than ranked as zero. |
| `RNK-002` | A ranked game holds one place per source whatever its releases, platforms or regions, and only while a current release proves global rating eligibility and its score rests on the source's minimum sample, an operator product setting per source (ADR-0042) whose defaults are 50 ratings for IGDB players and one rating for the Gameómetro community (owner decisions, 2026-10-26; IGDB lowered from 100 on 2026-10-27). The minimum decides ranking only; it never hides the score anywhere it is shown. |
| `RNK-003` | The order is the unrounded mean descending, then the number of ratings behind it descending, then `GameId` ascending; it is a deterministic order, not a confidence formula, and above the source's minimum every sample ranks alike, so a single community rating ranks like any other. |
| `RNK-004` | A place shows the ranked source's own reading with its exact count; it never shows another source's reading in its stead. |
| `RNK-005` | A platform-scoped ranking (#387) ranks only games for which one current release on a platform of the scope proves the eligibility of `RNK-002`, so a port still to come never qualifies a game on its platform; the game keeps one place and its global reading from the source, never a per-platform score. A place presents the eligible scope release chosen by the presentation precedence of `REL-013`, at its own precision. A ranking scope can represent a product platform, a curated family (`PCAT-001`) or the explicitly selected preferred platforms. |
| `RNK-006` | The annual TOPómetro (#612) applies `RNK-001`–`RNK-004` to at most ten distinct games first commercially launched from January 1 through the evaluation day in Europe/Madrid. The ten available years (#625) end with the current year. Past years evaluate releases through December 31 using today’s catalogue and ratings. The stored first date must fall inside an eligible, dated full or unknown-stage release at its recorded precision and in the same year. Any release of the game dated in an earlier year, at any stage (early access, advance access, beta and alpha included) and whatever its review, disqualifies it unless that release is cancelled or delayed (#739); releases after the year never do. Main games, remakes and standalone expansions can establish their own launch. Ports, remasters, expanded games and editions do not establish another launch, except that a remake qualifies as its own work. Until synchronization observes that signal for a work, an eligible product without a parent product's attention signals counts as an original work. An explicitly selected platform scope requires an effective full or unknown-stage release in that scope. Each source has independent minimum rating counts for the general annual list and the annual Indie list. Both lists use the same total ordering. |
| `RNK-007` | A ranking can restrict games to one catalogue genre (#625). Membership uses the full set of genres, including Indie as in `FEAT-005`, before counting, ordering or limiting. For each source take the lowest of the applicable list minimum and all explicit minimums on the selected platforms and genre. An unselected dimension contributes nothing, even when a game belongs to it. A ranking restricted to Spanish-developed games has its own list minimum per source, one for the general ranking and one for the annual ranking, also when its genre is Indie (#614); their defaults equal the general ones. |
| `PCAT-001` | A platform scope is all platforms, one product platform or a curated family of product platforms, never a new platform entity; a game belongs to it while one current release on a scope platform is not cancelled, and appears once however many such releases, regions or scope platforms it has. Membership claims only what the local catalogue holds, never exhaustive coverage. |
| `PCAT-002` | A game's presented release on a scope is one of its scope releases that has effectively occurred at the trusted evaluation date (`REL-012`), else one with a known date still expected, else a delayed or undated one; inside that class the presentation precedence of `REL-013` chooses, ending with the earliest date. Delayed evidence never occurs. |
| `PCAT-003` | Released and upcoming partition a scope by the presented release's occurrence; a known-year filter reads that release's own year and excludes an unknown date; dates keep their precision, and an unknown date is never ordered as a date. |
| `GOTY-001` | A Game of the Year edition records what The Game Awards announced for one year, with the official page it comes from. Scores, ratings, release attention and editorial lists never change it, and it never changes them. |
| `GOTY-002` | An edition's status follows from its content: without nominees they are pending, with nominees and no winner the winner is pending, and with a winner it is awarded. At most one nominee wins. |
| `GOTY-003` | One edition exists per year. Loading a year replaces its edition whole and never touches another year. |
| `GOTY-004` | A nominee keeps the title recorded in its edition and may name one catalogued game, at most once per edition. A nominee without a game stays in the edition. |
| `GOTY-005` | The section offers the ten latest loaded editions, newest first. The newest stays selected by default until a later year is loaded, so the change of calendar year alone never empties it. |
| `UPC-001` | An upcoming highlight's qualifying release is a launch (`ATT-007`: a full release or an unknown stage) on a scope platform, neither cancelled, delayed nor pending review, whose known date can only fall after the trusted evaluation date and inside the horizon of the operator's calendar months (six by default, ADR-0042): an exact day after it and no later than the horizon's last day, or a month or quarter that has not ended and ends by that day. A year or unknown date is never placed inside the horizon, and no coarser date is narrowed to a day. |
| `UPC-002` | A game is an upcoming highlight candidate of a scope (all platforms when omitted) while it has a qualifying release there and no scope release that has effectively occurred (`REL-012`, as `PCAT-002` decides it), and its stored evidence does not make it an edition rather than a distinct product. A release on another platform never disqualifies it. Only a candidate with release attention over the horizon is ranked (`ATT-006`, `POP-002`); one launched in an earlier month is a re-release there (`ATT-003`). |
| `UPC-003` | Upcoming highlights order the ranked candidates by release attention descending (`ATT-005`, or `ATT-009` for Spanish-developed games), then `GameId` ascending, show at most ten and never fill a place artificially; each game appears once, presented by one qualifying scope release under the `REL-013` precedence with the earliest date first. |
| `ORI-001` | A game is Spanish-developed (#614) when at least one company credited as its developer has Spain (ISO 3166-1 numeric 724) as its effective country. A publisher, language, setting, title or release region never qualifies it. A company that develops and publishes counts as a developer. |
| `ORI-002` | A company's effective country is the operator's correction while one exists, else the country the provider reports. Each developer is evaluated on its own, so correcting one never hides another from Spain. |
| `ORI-003` | The operator may include or exclude one game. That exception prevails over its developers until it is removed, and removing it restores the automatic result. |
| `ORI-004` | Without an exception or a Spanish developer, the origin is unknown while any developer lacks an effective country or no developer is credited; otherwise the game is not Spanish. Public views show only games classified as Spanish and never state another game's origin. |
| `ORI-005` | Corrections and exceptions always carry a justification and may carry an https source. Synchronization never changes them, and a provider answer that fails or lacks a country never erases the last valid provider country. |
| `PREF-001` | Preferred platforms belong to exactly one server-derived `UserId`; only that user reads or replaces them, and no other user's request, Keycloak attribute or public read ever carries them. |
| `PREF-002` | A preferred platform is a platform of the local taxonomy; a set is replaced as a whole, holds at most 50 platforms, and an invalid set changes nothing. |
| `PREF-003` | A saved choice, including an empty one, records that the user has chosen; a user who never chose is distinct from one who chose none. Turning preferences off for a view never changes the saved set. |
| `RAT-001` | Every score of a rating, a direct value or a platform's, is an integer 1–10. |
| `RAT-002` | At most one active rating exists per user/game. |
| `RAT-003` | Create requires authentication. |
| `RAT-004` | Only the owner updates/deletes. |
| `RAT-005` | Create/update require eligibility; owner delete does not. |
| `RAT-006` | Update changes the existing active rating. |
| `RAT-007` | Delete removes personal and aggregate contribution. |
| `RAT-008` | Invalid/failed operations preserve prior valid state. |
| `RAT-009` | Personal and aggregate ratings are distinct. |
| `RAT-010` | Rating identity is `UserId + GameId`, not a surrogate. |
| `RAT-011` | A rating names each played platform at most once, at most 50 of them, each a taxonomy platform; played platforms and their scores belong to the rating and are removed with it. |
| `RAT-012` | A rating has exactly one score source, a direct value or at least one scored platform, and contributes exactly one vote: the direct value or the mean of its scored platforms. |
| `RAT-013` | A newly named platform is one of the game's current release platforms; a platform already on the rating stays valid when catalogue evidence changes, and no platform is inferred. |
| `AGG-001` | Statistics use only active valid personal ratings. |
| `AGG-002` | Count equals the distribution-bucket sum; each rating sits in the bucket of its contribution rounded half up. |
| `AGG-003` | Count zero has no numeric mean. |
| `AGG-004` | Mean is the unweighted arithmetic mean of one unrounded contribution per rating. |
| `AGG-005` | Exposed mean is half-up to one decimal. |
| `AGG-006` | A platform's reading averages only explicit scores for that platform and counts users who gave one; platform counts are never voters. |
| `REV-001` | At most one review exists per user and game, whatever its moderation state; only its author writes or deletes it. |
| `REV-002` | A review text is plain text of 50 to 2,000 characters. |
| `REV-003` | Creating a review requires rating eligibility and an alias; editing and deleting one's own does not require eligibility. |
| `REV-004` | Visitors read only an approved text of a review that is not hidden. A waiting or refused text never replaces it. |
| `REV-005` | No review affects a rating, a mean, a count of ratings or a ranking. |
| `REV-006` | A report never changes a review's visibility; only an operator's decision does. |
| `REV-007` | An author publishes without approval only after two approved reviews since their last rejection or hiding. |
| `USR-001` | `Mis puntuaciones` exposes only the authenticated user's ratings. |
| `USR-002` | User scoping precedes personal search/sort/pagination. |

Physical deletion/audit, aggregate materialization, operational stale thresholds, and
any administrative interface remain implementation or later product decisions. The
import policy itself is a product rule; where it currently draws the line between an
independent work and a variant is owned by
[the use cases](../application/mvp-use-cases.md).
