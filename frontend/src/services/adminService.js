import { request } from './client'

/** Every facility with admin, courts and bookings_30d (confirmed, last 30 days). GET /api/admin/facilities */
export const listAllFacilities = () => request('/admin/facilities')

/** FR-066: system-wide summary for the last `days` (7, 30 or 90). GET /api/admin/summary?days= */
export const getSystemSummary = ({ days = 30 } = {}) => request('/admin/summary?days=' + days)
