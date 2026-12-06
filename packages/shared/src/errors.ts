export const ErrorCodes = {
  UNAUTHORIZED: 'UNAUTHORIZED',
  FORBIDDEN: 'FORBIDDEN',
  RESOURCE_NOT_FOUND: 'RESOURCE_NOT_FOUND',
  ATTENDEE_NOT_FOUND: 'ATTENDEE_NOT_FOUND',
  VALIDATION_ERROR: 'VALIDATION_ERROR',
  CONFLICT: 'CONFLICT',
  RATE_LIMITED: 'RATE_LIMITED',
  INTERNAL_ERROR: 'INTERNAL_ERROR',
} as const;

export type ErrorCode = typeof ErrorCodes[keyof typeof ErrorCodes];

export interface ApiError {
  code: ErrorCode | string;
  message: string;
  details?: Record<string, unknown>;
}

export interface ApiResponse<T> {
  data: T | null;
  error: ApiError | null;
}

export interface ConflictDetails extends Record<string, unknown> {
  your_changes: Record<string, unknown>;
  current_server_state: Record<string, unknown>;
  reason?: 'field_conflict' | 'target_deleted' | 'occurrence_identity_ambiguous' | 'attendee_roster_conflict';
  current_attendees?: Array<{
    user_id: string;
    response_status: 'accepted' | 'declined' | 'tentative' | 'pending' | null;
    is_optional: boolean;
  }>;
  conflicting_fields?: string[];
  occurrence_start?: string;
  base_values?: Record<string, unknown> | null;
}

export function successResponse<T>(data: T): ApiResponse<T> {
  return { data, error: null };
}

export function errorResponse(code: ErrorCode | string, message: string, details?: Record<string, unknown>): ApiResponse<null> {
  return { data: null, error: { code, message, details } };
}

export function conflictResponse(message: string, details: ConflictDetails): ApiResponse<null> {
  return {
    data: null,
    error: {
      code: ErrorCodes.CONFLICT,
      message,
      details,
    },
  };
}

export class AppError extends Error {
  constructor(
    public readonly code: ErrorCode | string,
    message: string,
    public readonly statusCode: number = 500,
    public readonly details?: Record<string, unknown>,
  ) {
    super(message);
    this.name = 'AppError';
  }
}

export class ConflictError extends AppError {
  constructor(message: string, public readonly conflictDetails: ConflictDetails) {
    super(ErrorCodes.CONFLICT, message, 409, conflictDetails);
    this.name = 'ConflictError';
  }
}
