const DECIMAL_PATTERN = /^(-?)(\d+)(?:\.(\d{1,4}))?$/;
const LOCAL_DATE_TIME_PATTERN =
  /^(\d{4})-(\d{2})-(\d{2})T(\d{2}):(\d{2})(?::(\d{2})(?:\.\d{1,9})?)?$/;

export function formatMoney(
  amount: string | null | undefined,
  currency?: string | null,
): string {
  if (!amount) {
    return "—";
  }
  const match = DECIMAL_PATTERN.exec(amount);
  if (!match) {
    return "—";
  }

  const sign = match[1] ?? "";
  const integer = (match[2] ?? "0").replace(/^0+(?=\d)/, "");
  const fraction = (match[3] ?? "").replace(/0+$/, "").padEnd(2, "0");
  const grouped = integer.replace(/\B(?=(\d{3})+(?!\d))/g, ",");
  const code = currency?.trim().toUpperCase();
  return `${sign}${grouped}.${fraction}${code ? ` ${code}` : ""}`;
}

export function formatShanghaiDateTime(
  value: string | null | undefined,
): string {
  if (!value) {
    return "—";
  }

  const local = LOCAL_DATE_TIME_PATTERN.exec(value);
  if (local) {
    const [, year, month, day, hour, minute, second = "00"] = local;
    return `${year}-${month}-${day} ${hour}:${minute}:${second} (UTC+8)`;
  }

  const instant = new Date(value);
  if (Number.isNaN(instant.getTime())) {
    return "—";
  }
  const parts = new Intl.DateTimeFormat("en-CA", {
    timeZone: "Asia/Shanghai",
    year: "numeric",
    month: "2-digit",
    day: "2-digit",
    hour: "2-digit",
    minute: "2-digit",
    second: "2-digit",
    hourCycle: "h23",
  }).formatToParts(instant);
  const part = (type: Intl.DateTimeFormatPartTypes) =>
    parts.find((item) => item.type === type)?.value ?? "";
  return `${part("year")}-${part("month")}-${part("day")} ${part("hour")}:${part("minute")}:${part("second")} (UTC+8)`;
}
