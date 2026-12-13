# ADR-0001: Reference IGDB cover images without copying binaries

- **Status:** Accepted
- **Date:** 2026-07-29
- **Owner:** Ruben Hernandez
- **Scope:** Private, non-commercial learning MVP

## Context

Covers materially improve game recognition, but API access does not imply ownership
of the artwork. Copying or proxying provider binaries would create storage,
redistribution and removal obligations outside the approved release mode. This is a
product and engineering boundary, not legal advice.

## Decision

Use approved IGDB covers in `provider_cdn_reference` mode:

- persist normalized provider identity, `image_id`, update time and the matching IGDB
  game reference, never the image binary;
- construct URLs only from IGDB's documented HTTPS template and allowlisted host,
  size and extension values;
- let the browser load the image directly from the IGDB CDN; no provider credential
  reaches the browser;
- show visible attribution and a source link wherever a cover is displayed;
- restrict image origins with Content Security Policy and apply an appropriate
  referrer policy;
- fall back to a product-owned image when a reference is missing, rejected or fails;
- never describe provider artwork as product-owned.

Normal browser/CDN caching is acceptable; an application-managed persistent binary
cache is not.

## Alternatives considered

- **Product-owned fallback for every game:** safe but too weak for recognition;
  retained only as the mandatory fallback.
- **Copy into product storage or proxy through the backend:** rejected because it
  expands rights, retention and operational obligations.
- **Second image provider:** deferred until measured IGDB coverage is insufficient.

## Consequences

The catalogue gains recognizable covers without owning or redistributing binaries,
and provider details remain isolated behind an adapter. Availability still depends
on a third-party CDN, attribution consumes interface space and arbitrary transforms
or permanent availability cannot be guaranteed.

## Amendment 2026-09-20

Owner decision: the visible attribution and source link are required on the game detail
page, which every displayed cover links to, and no longer on each catalogue release card.
The reference mode, the allowlisted host, the fallback rule and the prohibition on
describing provider artwork as product-owned are unchanged, and the API still delivers the
attribution with every provider cover.

## Amendment 2026-10-03

Owner decision ([#151](https://github.com/rubhern/videogame-platform/issues/151)): featured
discovery may also use IGDB artworks, screenshots and game logos, under the same
`provider_cdn_reference` mode, so that its landscape frames never stretch or crudely crop
a portrait cover:

- persist only the metadata of the hero image, card image and optional secondary-card logo
  selected per game (provider
  image identity, pixel dimensions, transparency, the game's IGDB page, source and
  observation time), never the image binary, and never every candidate;
- construct their URLs from the same template and allowlisted host, with one allowlisted
  size per rendition: `t_1080p` at hero scale and `t_720p` at card or contained scale;
  these fit renditions preserve source proportions for controlled browser cover cropping,
  avoiding a provider crop followed by another browser crop. Use `t_720p` PNG for a secondary-card logo; the fit rendition preserves its
  transparency, including sources rendered as an opaque box by the logo-specific token.
  Other featured images use `webp`;
- keep the attribution rule of the 2026-09-20 amendment: every featured image and logo
  links to the game detail page, which shows the IGDB attribution and source link, and the
  API delivers the attribution with each of them;
- keep the product-owned fallback, now with a landscape variant for featured frames, and
  fall back in the browser whenever an image fails to load. It is the last step everywhere
  except the featured hero, which tries it before its cover and keeps that cover, shown
  whole, only as the last resort.

Covers keep every rule above. Selection is deterministic and uses metadata only; the
featured-media rules are FEAT-003 and FEAT-004 in the
[domain model](../architecture/domain/mvp-domain-model.md).

## Amendment 2026-11-19 (proposed)

[ADR-0049](0049-insert-link-preview-metadata-into-the-served-entry-point.md) proposes one more
allowlisted extension: a link preview names the page's own `t_cover_big_2x` cover as `jpg`,
because several preview clients do not decode WebP. The preview client fetches it directly from
the IGDB CDN, and the preview links to the game page that shows the attribution. Every other rule
above is unchanged.

## Reconsider when

Public-release reconsideration is documented by the
[2026-10-14 investigation](../research/public-production-topology.md#provider-and-image-review).
Its findings do not prove rights. The [Product Brief](../product/product-brief.md#public-release-and-sustainability)
records the 2026-10-17 owner acceptance of public non-commercial uncertainty, without
advance suppression, and reconsideration on actual objections, including suspension.
Reference mode, attribution and no copied binaries remain unchanged; the [public gates](../development/delivery-lifecycle.md#public-production-gates)
require a recorded rights/attribution decision before exposure.

Reopen before a public or commercial release, monetization, binary copying or
proxying, use of another host, or a material provider-terms change. The approved
release mode and provider evidence are recorded in the
[provider spike](../research/game-data-providers-spike.md).

## Amendment 2026-11-22

Owner decision ([#589](https://github.com/rubhern/videogame-platform/issues/589)): the
operator-only weekly social carousel may draw IGDB covers and artwork into the PNG slides an
operator exports and posts on Gameómetro's own social profiles. This is a deliberate exception to
reference mode, limited to that export. The browser loads the images from the allowlisted CDN with
a cross-origin request and paints them into an in-memory canvas. Gameómetro still stores no image
binary, and its server makes no provider call. The exported file re-encodes the images, and the
operator posts it to a third party. The owner accepts the rights uncertainty this
redistribution adds to the one already accepted for the site. The closing slide credits **Datos e
imágenes: IGDB**. The slides keep the provider's images whole or cropped, never altered or
presented as product-owned.

Reopen the exception, and return the carousel to product-owned imagery, on a rights complaint,
on an IGDB or Twitch terms change that covers redistribution, or when publishing becomes
automated.

## Amendment 2026-11-27

Owner decision ([#619](https://github.com/rubhern/videogame-platform/issues/619)): a player's
public profile image may draw the IGDB covers of the games that profile already shows publicly.
This extends the 2026-11-22 exception from the operator's carousel to an export each player makes
deliberately from **Mi perfil**, and to nothing else. The player's browser loads the covers from
the allowlisted CDN with a cross-origin request, paints them whole or cropped into an in-memory
canvas, and re-encodes the PNG the player downloads or hands to another app. Gameómetro's server
neither stores the image nor makes a provider call for it. The image credits **Datos e imágenes:
IGDB**, and a cover that fails to load becomes the product fallback with the game's title. The
owner accepts the added rights uncertainty of redistribution by players.

Reopen this extension together with the carousel's, and return the profile image to product-owned
imagery, on a rights complaint, on an IGDB or Twitch terms change that covers redistribution, or
when an image is published or stored by Gameómetro rather than exported by the player.

## Amendment 2026-12-07

Owner decision ([#691](https://github.com/rubhern/videogame-platform/issues/691)): IGDB covers
and artwork may appear in any piece published on Gameómetro's own social profiles, in any format,
including video, whether the owner or an agent prepares it and whether it is posted by hand or by
a scheduling tool. This widens the 2026-11-22 exception beyond the weekly carousel export and
removes its reopening on automated publishing. The owner's reasoning is that the profiles are
non-commercial: nothing earns money from the images and nothing sells them. That narrows the
rights uncertainty but does not remove it, and the owner accepts what remains.

The 2026-11-22 conditions still apply to every piece. Gameómetro stores no image binary for it,
and its server makes no provider call. The images stay whole or cropped, never altered or
presented as product-owned. The piece itself credits **Datos e imágenes: IGDB**, on a slide or
in a video frame, as the [brand voice guide](../marketing/brand-voice.md#credits-and-facts)
requires.

Withdraw the affected piece on a rights complaint. Reopen the exception on an IGDB or Twitch
terms change that covers redistribution, on any commercial use of a profile that shows the
images (monetization, sponsorship, paid promotion), or before the images are published from an
account that is not Gameómetro's.
