export interface CsrfTokenState {
  headerName: string;
  token: string;
}

let currentToken: CsrfTokenState | null = null;

export function readCsrfToken(): CsrfTokenState | null {
  return currentToken;
}

export function writeCsrfToken(token: CsrfTokenState): void {
  currentToken = Object.freeze({ ...token });
}

export function clearCsrfToken(): void {
  currentToken = null;
}
