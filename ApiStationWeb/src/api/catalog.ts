import { apiRequest } from "./http";
import { normalizedPageQuery, withQuery } from "./query";
import type {
  DecimalAmount,
  Identifier,
  PageQuery,
  PageResult,
} from "./types";

export interface CountryOption {
  id: Identifier;
  countryCode: string;
  dialCode: string | null;
  nameCn: string;
  nameEn: string | null;
  iconUrl: string | null;
}

export interface ServiceOption {
  id: Identifier;
  serviceCode: string;
  serviceName: string;
  platformName: string | null;
  description: string | null;
  iconUrl: string | null;
}

export interface ProductItem {
  id: Identifier;
  skuCode: string;
  countryId: Identifier;
  countryCode: string;
  countryName: string;
  serviceId: Identifier;
  serviceCode: string;
  serviceName: string;
  operatorCode: string | null;
  salePrice: DecimalAmount;
  currency: string;
  validitySeconds: string;
  dailyLimitPerUser: string | null;
}

export interface ProductQuery extends PageQuery {
  countryId?: Identifier;
  serviceId?: Identifier;
}

export function listCountries(): Promise<CountryOption[]> {
  return apiRequest<CountryOption[]>("/api/countries");
}

export function listServices(): Promise<ServiceOption[]> {
  return apiRequest<ServiceOption[]>("/api/services");
}

export function searchProducts(
  query: ProductQuery = {},
): Promise<PageResult<ProductItem>> {
  const page = normalizedPageQuery(query);
  return apiRequest<PageResult<ProductItem>>(
    withQuery("/api/products", {
      countryId: query.countryId,
      serviceId: query.serviceId,
      ...page,
    }),
  );
}
