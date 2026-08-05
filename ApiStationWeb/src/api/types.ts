export interface ApiErrorDetail {
  field: string;
  message: string;
}

export interface ApiResponse<T> {
  success: boolean;
  code: string;
  message: string;
  data: T | null;
  errors: ApiErrorDetail[];
  timestamp: string;
}

export type Identifier = string;
export type Version = string;
export type DecimalAmount = string;
export type LocalDateTime = string;

export interface PageResult<T> {
  items: T[];
  page: string;
  size: string;
  totalElements: string;
  totalPages: string;
}

export interface PageQuery {
  page?: number;
  size?: number;
}

export type QueryValue =
  | string
  | number
  | boolean
  | null
  | undefined
  | readonly string[];
