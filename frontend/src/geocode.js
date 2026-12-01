import { api } from './api.js'

// Best effort: an unreachable geocoder must never stop an operator from saving a store,
// so every failure degrades to "no suggestion" instead of an error.
export async function reverseGeocode(lon, lat) {
  try {
    const result = await api('/geocode?lon=' + lon + '&lat=' + lat)
    return result?.found ? result.address : ''
  } catch {
    return ''
  }
}