import { api } from './api';
import type { ServiceType } from './bookings';

export type PaymentStatus = 'PENDING' | 'SUCCEEDED' | 'FAILED';

/** What the rider sees about a charge. Only the provider reference is shown, never card details. */
export interface Payment {
  bookingId: string;
  amount: number;
  currency: string;
  status: PaymentStatus;
  attempts: number;
  reference: string | null;
  failureReason: string | null;
  createdAt: string;
  updatedAt: string;
}

export interface Invoice {
  invoiceNumber: string;
  bookingId: string;
  serviceType: ServiceType;
  distanceKm: number;
  minutes: number;
  fareSource: 'ESTIMATE' | 'METERED';
  subtotal: number;
  taxRate: number;
  taxAmount: number;
  total: number;
  currency: string;
  issuedAt: string;
}

/** The payment for a trip, or null if none exists yet (204). */
export async function getPayment(bookingId: string): Promise<Payment | null> {
  return (await api<Payment | undefined>(`/api/bookings/${bookingId}/payment`)) ?? null;
}

/** The invoice, or null until the trip is paid (204). */
export async function getInvoice(bookingId: string): Promise<Invoice | null> {
  return (await api<Invoice | undefined>(`/api/bookings/${bookingId}/invoice`)) ?? null;
}

/** Pay (again). Safe to repeat: a trip that is already paid is never charged a second time. */
export const payNow = (bookingId: string) =>
  api<Payment>(`/api/bookings/${bookingId}/payment/retry`, { method: 'POST' });

/** One short line about where the payment stands. */
export function paymentLine(p: Payment | null): string {
  if (!p) return 'Payment not started yet';
  switch (p.status) {
    case 'SUCCEEDED':
      return 'Paid';
    case 'FAILED':
      return p.failureReason ? `Payment failed: ${p.failureReason}` : 'Payment failed';
    default:
      return 'Payment pending';
  }
}

/** True when the rider should be offered a "Pay now" button. */
export const canPay = (p: Payment | null): boolean => !p || p.status !== 'SUCCEEDED';
