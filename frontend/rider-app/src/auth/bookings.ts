import { api } from './api';

export type ServiceType = 'BIKE' | 'AUTO' | 'CAR_MINI' | 'CAR_SEDAN' | 'CAR_SUV';
export type BookingStatus = 'REQUESTED' | 'MATCHED' | 'ARRIVED' | 'STARTED' | 'COMPLETED' | 'CANCELLED' | 'EXPIRED';

export type ParcelSize = 'SMALL' | 'MEDIUM' | 'LARGE';

export const PARCEL_SIZE_LABELS: Record<ParcelSize, string> = {
  SMALL: 'Small · up to 5 kg',
  MEDIUM: 'Medium · up to 15 kg',
  LARGE: 'Large · up to 30 kg',
};

/** What the rider types in to send a parcel. */
export interface ParcelInput {
  senderName: string;
  senderPhone: string;
  receiverName: string;
  receiverPhone: string;
  size: ParcelSize;
  weightKg: number;
  description: string;
  notes?: string;
}

/**
 * A parcel as the API shows it. Contacts and notes are null unless you are the rider or the assigned driver, and the
 * delivery code is only ever sent to the rider (the receiver tells it to the driver).
 */
export interface Parcel {
  size: ParcelSize;
  weightKg: number;
  description: string;
  senderName: string | null;
  senderPhone: string | null;
  receiverName: string | null;
  receiverPhone: string | null;
  notes: string | null;
  deliveryCode: string | null;
  failedCodeAttempts: number;
}

export interface Place {
  lat: number;
  lng: number;
  address?: string;
}

export interface FareQuote {
  serviceType: ServiceType;
  distanceKm: number;
  estimatedMinutes: number;
  fare: number;
  currency: string;
  /** 1 = normal price; above 1 means high demand is raising the fare. */
  surgeMultiplier?: number;
}

export interface Booking {
  id: string;
  status: BookingStatus;
  serviceType: ServiceType;
  pickup: Place;
  drop: Place;
  distanceKm: number;
  estimatedMinutes: number;
  estimatedFare: number;
  finalFare: number | null;
  currency: string;
  driverId: string | null;
  createdAt: string;
  updatedAt: string;
  /** Set when the trip completes. Null figures mean the fare was not metered. */
  actualDistanceKm?: number | null;
  actualMinutes?: number | null;
  fareSource?: 'ESTIMATE' | 'METERED' | null;
  /** The pickup time the rider asked for; null/absent for a ride requested now. */
  scheduledFor?: string | null;
  /** Present when this booking is a parcel delivery. */
  parcel?: Parcel | null;
  /** The rider chose to share the car with others going the same way (cheaper fare). */
  pooled?: boolean;
  surgeMultiplier?: number;
}

export interface BookingPage {
  items: Booking[];
  nextCursor: string | null;
}

/** The trip steps a driver performs once a ride is theirs. Taking the ride itself is an OFFER (see offers.ts). */
export type DriverAction = 'arrive' | 'start' | 'complete';

/** Prices for every service type. The server computes them; the client never sends a price. */
export const estimateFares = (pickup: Place, drop: Place, options: { parcelSize?: ParcelSize; pool?: boolean } = {}) =>
  api<FareQuote[]>('/api/bookings/estimate', {
    body: { pickup, drop, ...(options.parcelSize ? { parcelSize: options.parcelSize } : {}), ...(options.pool ? { pool: true } : {}) },
  });

/**
 * Books a ride. Pass an idempotency key (see RetryKey) so that retrying the same request returns the booking
 * already made instead of creating a second one.
 */
export const createBooking = (
  serviceType: ServiceType, pickup: Place, drop: Place, idempotencyKey?: string,
  /** ISO-8601 pickup time for a ride booked in advance; omit for a ride now. */
  scheduledFor?: string,
  /** Send a parcel instead of a passenger; serviceType is then the vehicle that carries it. */
  parcel?: ParcelInput,
  options: {
    /** Share the car with others going the same way, for a lower fare. */
    pool?: boolean;
    /** The fare the rider saw. If it has gone up the server refuses with FARE_CHANGED instead of charging more. */
    expectedFare?: number;
  } = {},
) =>
  api<Booking>('/api/bookings', {
    body: { serviceType, pickup, drop, ...(scheduledFor ? { scheduledFor } : {}), ...(parcel ? { parcel } : {}),
            ...(options.pool ? { pool: true } : {}), ...(options.expectedFare !== undefined ? { expectedFare: options.expectedFare } : {}) },
    headers: idempotencyKey ? { 'Idempotency-Key': idempotencyKey } : undefined,
  });

/** Moves a scheduled ride to a new pickup time (ISO-8601). Only works while no driver has the ride. */
export const rescheduleBooking = (id: string, scheduledFor: string) =>
  api<Booking>(`/api/bookings/${id}/reschedule`, { body: { scheduledFor } });

export const cancelBooking = (id: string) => api<Booking>(`/api/bookings/${id}/cancel`, { method: 'POST' });

/** My bookings, newest first. Pass the previous page's nextCursor to get the next page. */
export function listBookings(opts: { cursor?: string | null; status?: BookingStatus; limit?: number } = {}) {
  const query = new URLSearchParams();
  query.set('limit', String(opts.limit ?? 20));
  if (opts.status) query.set('status', opts.status);
  if (opts.cursor) query.set('cursor', opts.cursor);
  return api<BookingPage>(`/api/bookings?${query.toString()}`);
}

/** For a parcel, `complete` needs the delivery code the receiver gave the driver. */
export const driverAction = (id: string, action: DriverAction, deliveryCode?: string) =>
  api<Booking>(`/api/bookings/${id}/${action}`, { method: 'POST', body: deliveryCode ? { deliveryCode } : undefined });

export const SERVICE_LABELS: Record<ServiceType, string> = {
  BIKE: 'Bike',
  AUTO: 'Auto',
  CAR_MINI: 'Car · Mini',
  CAR_SEDAN: 'Car · Sedan',
  CAR_SUV: 'Car · SUV',
};

export const SERVICE_ICONS: Record<ServiceType, string> = {
  BIKE: '🏍️',
  AUTO: '🛺',
  CAR_MINI: '🚗',
  CAR_SEDAN: '🚘',
  CAR_SUV: '🚙',
};

export const SERVICE_TAGLINES: Record<ServiceType, string> = {
  BIKE: 'Fastest through traffic',
  AUTO: 'Affordable city rides',
  CAR_MINI: 'Comfortable hatchbacks',
  CAR_SEDAN: 'Extra legroom',
  CAR_SUV: 'Room for the whole group',
};

export function formatMoney(amount: number, currency: string): string {
  return new Intl.NumberFormat('en-IN', { style: 'currency', currency }).format(amount);
}

/**
 * One line explaining how a completed trip was priced, or null while it is not finished. A metered fare shows what
 * was actually driven next to the quote; otherwise it says the quote stood.
 */
export function fareNote(b: Pick<Booking, 'status' | 'fareSource' | 'actualDistanceKm' | 'actualMinutes' | 'estimatedFare' | 'finalFare' | 'currency'>): string | null {
  if (b.status !== 'COMPLETED') return null;
  if (b.fareSource === 'METERED' && b.actualDistanceKm != null && b.actualMinutes != null) {
    const quoted = formatMoney(b.estimatedFare, b.currency);
    const capped = b.finalFare !== null && Math.abs(b.finalFare - b.estimatedFare * 1.5) < 0.01; // billed at the ceiling
    return `Metered: ${b.actualDistanceKm.toFixed(1)} km · ${b.actualMinutes} min (quoted ${quoted})${capped ? ' · capped at 1.5× the quote' : ''}`;
  }
  return 'Fare as quoted: no trip data was available to meter it';
}
