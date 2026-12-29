# UTM convention for shared links

- **Status:** Accepted (owner decision, 2026-12-06)
- **Owner:** Ruben Hernandez

Every link Gameómetro publishes from its own social accounts, in its profiles, its posts
or its replies in other people's threads, carries UTM parameters, so GA4
attributes the visit to that network instead of "direct": in-app browsers often drop the
referrer. [ADR-0038](../decisions/0038-measure-product-use-with-consent-gated-ga4.md#campaign-attribution-amendment-650)
owns why and how the values reach GA4. This page owns the vocabulary and the links.

## Vocabulary

The frontend sends only these exact lowercase values. Any other `utm_source` or
`utm_medium` value drops the whole campaign; any other `utm_campaign` value drops only
the campaign. The allowlist in `frontend/src/features/analytics/campaign.ts` must change
in the same reviewed change as this table.

| Parameter | Allowed values | Meaning |
|---|---|---|
| `utm_source` | `instagram`, `x`, `tiktok`, `youtube` | The network the link was published on |
| `utm_medium` | `social` | Always `social`, so GA4's default channel grouping files every network as Organic Social |
| `utm_campaign` | `bio` | The fixed link in a profile's bio or website field |
| | `weekly-carousel` | The link the [social carousel tool](../development/operations-runbook.md#weekly-and-monthly-social-carousels) writes for a week. Kept valid, but no weekly carousel is published now ([carousels](departments.md#carousels)) |
| | `monthly-carousel` | The monthly Destacados carousel |
| | `video` | The link that accompanies a short vertical video ([video ideas](departments.md#video-ideas) and the [weekly release video](departments.md#weekly-release-video)) |
| | `radar` | The link in a [community radar](departments.md#community-radar) reply posted from Gameómetro's own account |

Never add `utm_term`, `utm_content` or any value that names a person, post or account:
the frontend discards them, and the repository is public.

Canonical URLs never carry a query string, so these parameters create no duplicate page
for search engines.

## Links to copy

Profile bio or website field:

| Profile | Link |
|---|---|
| Instagram | `https://gameometro.com/?utm_source=instagram&utm_medium=social&utm_campaign=bio` |
| X | `https://gameometro.com/?utm_source=x&utm_medium=social&utm_campaign=bio` |
| TikTok | `https://gameometro.com/?utm_source=tiktok&utm_medium=social&utm_campaign=bio` |
| YouTube | `https://gameometro.com/?utm_source=youtube&utm_medium=social&utm_campaign=bio` |

Carousels, where the network makes a post's link clickable (X; an Instagram caption
link is not clickable, so Instagram relies on the bio link):

```text
https://gameometro.com/lanzamientos/destacados?week=YYYY-Www&utm_source=x&utm_medium=social&utm_campaign=weekly-carousel
https://gameometro.com/lanzamientos/destacados?month=YYYY-MM&utm_source=x&utm_medium=social&utm_campaign=monthly-carousel
```

Use the generated X caption to fill in the selected ISO week or calendar month.

Videos and community radar replies. Use the page the video or the reply is about, and set
`utm_source` to the network it is published on:

```text
https://gameometro.com/<path>?utm_source=youtube&utm_medium=social&utm_campaign=video
https://gameometro.com/<path>?utm_source=x&utm_medium=social&utm_campaign=radar
```

When the page's address already has a query, such as a search, join the parameters with
`&` instead of `?`. A video whose link is not clickable relies on the bio link, so its
visits count as `bio`, not `video`.

Links on networks without a `utm_source` value, such as Reddit, forums and Discord, carry
no parameters.

## Checking a link

1. Open the link in a private window and accept analytics in the consent notice.
2. In GA4 **Realtime**, the visit shows the expected source and medium (for example
   `instagram / social`). Realtime can take a minute.
3. The page's canonical link (`<link rel="canonical">` in the served document) stays the
   path without the query.
