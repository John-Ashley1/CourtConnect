import { request, qs } from './client'

// Facility administrator: booking records, cancellation and QR check-in at their own facilities.

/**
 * filters: { q (ref or player name), status, facilityId, period: 'upcoming' | 'today' | 'week' | 'month' | 'all',
 *            payment: 'PAID' | 'REFUND_DUE' | 'REFUNDED' | 'FAILED' | 'PENDING' | 'NONE' }
 * One page: { items, page, size, total_items, total_pages, paid_total, refund_due_total, refund_due_count }.
 * GET /api/facility-bookings?q=&status=&facilityId=&period=&payment=&page=&size=
 */
export const listFacilityBookings = ({ q = '', status = '', facilityId = '', period = 'upcoming', payment = '', page = 0, size = 20 } = {}) =>
  request('/facility-bookings' + qs({ q, status, facilityId, period, payment, page, size }))

/** The facility returned a cancelled booking's payment: Refund due → Refunded; the player is notified. POST /api/facility-bookings/{bookingId}/refund */
export const markRefunded = (bookingId) => request(`/facility-bookings/${bookingId}/refund`, { method: 'POST' })

/** Pending → Confirmed (payment arranged with the facility); slots become Booked; the player is notified. POST /api/facility-bookings/{bookingId}/confirm */
export const confirmFacilityBooking = (bookingId) => request(`/facility-bookings/${bookingId}/confirm`, { method: 'POST' })

/** Releases the slots and notifies the player. POST /api/facility-bookings/{bookingId}/cancel */
export const cancelFacilityBooking = (bookingId) => request(`/facility-bookings/${bookingId}/cancel`, { method: 'POST' })

/** FR-028: looks up a booking code (QR content) at the admin's facilities. GET /api/check-in/{code} */
export const verifyBookingCode = (code) => request(`/check-in/${encodeURIComponent(code.trim().toUpperCase())}`)

/** FR-028: checks the player in (Confirmed, on the day from 1 hour before the start until it ends, once). POST /api/check-in/{bookingId} */
export const confirmCheckIn = (bookingId) => request(`/check-in/${bookingId}`, { method: 'POST' })

/** FR-059: a booking's history, with staff names (own facilities only). GET /api/facility-bookings/{bookingId}/history */
export const getFacilityBookingHistory = (bookingId) => request(`/facility-bookings/${bookingId}/history`)
