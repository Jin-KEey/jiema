import { describe, expect, it } from "vitest";

import {
  normalizeCurrency,
  validatePassword,
  validateRechargeAmount,
  validateUsername,
} from "./validation";

describe("authentication validation", () => {
  it.each(["Abcd", "User_123", "a1234567890123456789012345678901"])(
    "accepts a backend-compatible username: %s",
    (username) => {
      expect(validateUsername(username).valid).toBe(true);
    },
  );

  it.each(["", "1user", "abc", "user-name", "含中文"])(
    "rejects an invalid username: %s",
    (username) => {
      expect(validateUsername(username).valid).toBe(false);
    },
  );

  it("accepts a visible ASCII password with all required groups", () => {
    expect(validatePassword("Correct9!").valid).toBe(true);
  });

  it.each(["short1!", "lowercase9!", "UPPERCASE9!", "NoDigits!", "NoSpecial9", "Correct9！"])(
    "rejects a password outside the backend policy: %s",
    (password) => {
      expect(validatePassword(password).valid).toBe(false);
    },
  );
});

describe("wallet validation", () => {
  it.each(["0.0001", "1", "1.2300", "999999999999999.9999", "0001.20"])(
    "accepts a lossless recharge decimal: %s",
    (amount) => {
      expect(validateRechargeAmount(amount).valid).toBe(true);
    },
  );

  it.each(["", "0", "0.0000", "0.00001", "1e3", "-1", ".5", "1000000000000000"])(
    "rejects a recharge amount outside the backend decimal contract: %s",
    (amount) => {
      expect(validateRechargeAmount(amount).valid).toBe(false);
    },
  );

  it("normalizes only three-letter currency codes", () => {
    expect(normalizeCurrency(" cny ")).toBe("CNY");
    expect(normalizeCurrency("CN1")).toBeNull();
    expect(normalizeCurrency("USDT")).toBeNull();
  });
});
