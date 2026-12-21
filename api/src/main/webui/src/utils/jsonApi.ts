import { JsonApiError } from '@/api/types';

/**
 * Whether a value is an embedded JSON:API error rather than a usable value.
 * The API marks these with `meta.type === 'error'`.
 */
export function isJsonApiError(value: unknown): value is JsonApiError {
  return (
    typeof value === 'object' &&
    value !== null &&
    (value as JsonApiError).meta?.type === 'error'
  );
}
