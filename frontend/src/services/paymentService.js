import { request, qs } from './client'

// Xendit (test mode): the backend creates a Xendit invoice and the player pays on Xendit's checkout page
// (GCash, Maya or card). Xendit sends them back to /player/checkout/{id}?paid=1 (or ?cancelled=1); the backend
// then asks Xendit's API for the result. A Xendit callback (webhook) confirms it too when the backend is reachable.

/** Payment methods offered on Xendit's checkout page (the player picks one there). */
export const PAYMENT_METHODS = ['GCash', 'Maya', 'Credit / debit card']

/** { online_payment, provider }: online_payment is false until XENDIT_SECRET_KEY is set; then the facility confirms bookings. GET /api/payments/config */
export const getPaymentConfig = () => request('/payments/config')

/** Starts paying a Pending booking → { checkout_url } (Xendit's checkout page). POST /api/payments/checkout { bookingId } */
export const startPayment = (bookingId) => request('/payments/checkout', { method: 'POST', body: { bookingId } })

/** Back from Xendit: asks the backend to check the payment with Xendit; returns the (possibly now Confirmed) booking. POST /api/payments/{bookingId}/verify */
export const verifyPayment = (bookingId) => request(`/payments/${bookingId}/verify`, { method: 'POST' })

/** Back from Xendit without paying: closes the open checkout (payment Failed); the booking stays Pending. POST /api/payments/{bookingId}/abandon */
export const abandonPayment = (bookingId) => request(`/payments/${bookingId}/abandon`, { method: 'POST' })

/** The player's payment attempts, newest first, one page (FR-027). GET /api/payments/mine?page=&size= */
export const listMyPayments = ({ page = 0, size = 20 } = {}) => request('/payments/mine' + qs({ page, size }))
