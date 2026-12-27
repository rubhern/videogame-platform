import { describe, expect, it } from "vitest";

import { campaignQuery } from "./campaign";

describe("campaignQuery", () => {
  it("keeps a known source, medium and campaign in a fixed order", () => {
    expect(campaignQuery("?utm_campaign=weekly-carousel&utm_medium=social&utm_source=x")).toBe(
      "?utm_source=x&utm_medium=social&utm_campaign=weekly-carousel",
    );
    expect(campaignQuery("?month=2027-01&utm_source=x&utm_medium=social&utm_campaign=monthly-carousel")).toBe(
      "?utm_source=x&utm_medium=social&utm_campaign=monthly-carousel",
    );
    expect(campaignQuery("?utm_source=instagram&utm_medium=social")).toBe(
      "?utm_source=instagram&utm_medium=social",
    );
    expect(campaignQuery("?utm_source=youtube&utm_medium=social&utm_campaign=bio")).toBe(
      "?utm_source=youtube&utm_medium=social&utm_campaign=bio",
    );
    expect(campaignQuery("?utm_source=tiktok&utm_medium=social&utm_campaign=video")).toBe(
      "?utm_source=tiktok&utm_medium=social&utm_campaign=video",
    );
    expect(campaignQuery("?q=zelda&utm_source=x&utm_medium=social&utm_campaign=radar")).toBe(
      "?utm_source=x&utm_medium=social&utm_campaign=radar",
    );
  });

  it("drops only an unknown campaign", () => {
    expect(campaignQuery("?utm_source=instagram&utm_medium=social&utm_campaign=alice%40example.com")).toBe(
      "?utm_source=instagram&utm_medium=social",
    );
  });

  it("drops the whole campaign for an unknown or missing source or medium", () => {
    expect(campaignQuery("?utm_source=newsletter&utm_medium=social&utm_campaign=bio")).toBe("");
    expect(campaignQuery("?utm_source=instagram&utm_medium=cpc&utm_campaign=bio")).toBe("");
    expect(campaignQuery("?utm_source=Instagram&utm_medium=social")).toBe("");
    expect(campaignQuery("?utm_medium=social")).toBe("");
    expect(campaignQuery("")).toBe("");
  });

  it("never carries any other parameter", () => {
    expect(campaignQuery("?q=zelda&utm_source=x&utm_medium=social&utm_term=secret&gclid=1")).toBe(
      "?utm_source=x&utm_medium=social",
    );
  });
});
