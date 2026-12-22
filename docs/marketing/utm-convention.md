# UTM convention for shared links

- **Status:** Accepted (owner decision, 2026-12-06)
- **Owner:** Ruben Hernandez

Every link Gameómetro publishes on its own social profiles carries UTM parameters, so GA4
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
| | `weekly-carousel` | The link that accompanies the [weekly social carousel](../development/operations-runbook.md#weekly-and-monthly-social-carousels) |
| | `monthly-carousel` | The monthly Destacados carousel |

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

## Checking a link

1. Open the link in a private window and accept analytics in the consent notice.
2. In GA4 **Realtime**, the visit shows the expected source and medium (for example
   `instagram / social`). Realtime can take a minute.
3. The page's canonical link (`<link rel="canonical">` in the served document) stays the
   path without the query.
