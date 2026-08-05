export interface ValidationResult {
  valid: boolean;
  message: string | null;
}

const USERNAME_PATTERN = /^[A-Za-z][A-Za-z0-9_]{3,31}$/;
const VISIBLE_ASCII_PATTERN = /^[\x21-\x7e]+$/;
const CURRENCY_PATTERN = /^[A-Za-z]{3}$/;
const DECIMAL_INPUT_PATTERN = /^(\d+)(?:\.(\d{1,4}))?$/;

export function validateUsername(value: string): ValidationResult {
  if (!value) {
    return { valid: false, message: "请输入用户名。" };
  }
  if (!USERNAME_PATTERN.test(value)) {
    return {
      valid: false,
      message: "用户名需为 4–32 位，以字母开头，仅含字母、数字和下划线。",
    };
  }
  return { valid: true, message: null };
}

export function validatePassword(value: string): ValidationResult {
  if (value.length < 8 || value.length > 72) {
    return { valid: false, message: "密码长度需为 8–72 位。" };
  }
  if (!VISIBLE_ASCII_PATTERN.test(value)) {
    return { valid: false, message: "密码只能使用可见 ASCII 字符。" };
  }
  if (
    !/[a-z]/.test(value) ||
    !/[A-Z]/.test(value) ||
    !/\d/.test(value) ||
    !/[^A-Za-z0-9]/.test(value)
  ) {
    return {
      valid: false,
      message: "密码必须包含大写字母、小写字母、数字和特殊字符。",
    };
  }
  return { valid: true, message: null };
}

export function normalizeCurrency(value: string): string | null {
  const normalized = value.trim().toUpperCase();
  return CURRENCY_PATTERN.test(normalized) ? normalized : null;
}

export function validateRechargeAmount(value: string): ValidationResult {
  const normalized = value.trim();
  const match = DECIMAL_INPUT_PATTERN.exec(normalized);
  if (!match) {
    return {
      valid: false,
      message: "金额必须是普通十进制字符串，最多保留 4 位小数。",
    };
  }

  const integer = (match[1] ?? "").replace(/^0+(?=\d)/, "");
  if (integer.length > 15) {
    return { valid: false, message: "金额整数部分最多 15 位。" };
  }

  const fraction = match[2] ?? "";
  if (integer === "0" && (!fraction || /^0+$/.test(fraction))) {
    return { valid: false, message: "金额不得小于 0.0001。" };
  }
  return { valid: true, message: null };
}
