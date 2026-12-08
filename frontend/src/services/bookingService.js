import { request, qs } from './client'

// Each booking comes with its slot (and slots), end_time, hours, court, facility, payment and player.

/**
 * The signed-in player's bookings, one page: { items, page, size, total_items, total_pages, current_count, previous_count }.
 * view: 'current' (soonest first) | 'previous' (newest first) | 'all'. GET /api/bookings/mine?view=&page=&size=
 */
export const listMyBookings = ({ view = 'all', page = 0, size = 20 } = {}) => request('/bookings/mine' + qs({ view, page, size }))

/** One booking of the signed-in player. GET /api/bookings/{bookingId} */
export const getBooking = (bookingId) => request(`/bookings/${bookingId}`)

/** Holds consecutive Available slots as a Pending booking while the player pays. POST /api/bookings { courtId, slotIds } */
export const holdSlots = ({ courtId, slotIds }) => request('/bookings', { method: 'POST', body: { courtId, slotIds } })

/** Cancels an upcoming Pending/Confirmed booking and releases its slots. POST /api/bookings/{bookingId}/cancel */
export const cancelBooking = (bookingId) => request(`/bookings/${bookingId}/cancel`, { method: 'POST' })

/** FR-059: the booking's history (status changes, payment, check-in). GET /api/bookings/{bookingId}/history */
export const getBookingHistory = (bookingId) => request(`/bookings/${bookingId}/history`)
