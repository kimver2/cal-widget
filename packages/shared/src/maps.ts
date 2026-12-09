import type { CalendarEvent, MapLinks } from './types.ts';

type LocationFields = Pick<
  CalendarEvent,
  'location' | 'location_address' | 'location_lat' | 'location_lng' | 'location_url'
>;

export function sanitizeHttpUrl(raw?: string | null): string | null {
  const trimmed = raw?.trim();
  if (!trimmed) return null;
  try {
    const parsed = new URL(trimmed);
    if (parsed.protocol === 'http:' || parsed.protocol === 'https:') {
      return parsed.toString();
    }
    return null;
  } catch {
    return null;
  }
}

/**
 * Builds sanitized map deep-links (Google Maps, Naver Map, KakaoMap, geo URI)
 * from event location fields. Rejects unsafe URL schemes and out-of-range coordinates.
 */
export function buildMapLinks(loc: LocationFields): MapLinks | null {
  const name = loc.location?.trim() || '';
  const address = loc.location_address?.trim() || '';
  const customUrl = sanitizeHttpUrl(loc.location_url);
  const hasCoords =
    typeof loc.location_lat === 'number' &&
    Number.isFinite(loc.location_lat) &&
    loc.location_lat >= -90 &&
    loc.location_lat <= 90 &&
    typeof loc.location_lng === 'number' &&
    Number.isFinite(loc.location_lng) &&
    loc.location_lng >= -180 &&
    loc.location_lng <= 180;

  if (!name && !address && !hasCoords && !customUrl) {
    return null;
  }

  const coordsText = hasCoords ? `${loc.location_lat},${loc.location_lng}` : '';
  const label = name || address || coordsText || customUrl || '';
  const textQuery = address || name || coordsText;
  const googleQuery = hasCoords ? coordsText : textQuery;

  const encodedText = textQuery ? encodeURIComponent(textQuery) : '';
  const encodedGoogle = googleQuery ? encodeURIComponent(googleQuery) : '';
  const encodedLabel = encodeURIComponent(label);

  return {
    label,
    googleMaps: encodedGoogle
      ? `https://www.google.com/maps/search/?api=1&query=${encodedGoogle}`
      : null,
    naverMap: encodedText ? `https://map.naver.com/p/search/${encodedText}` : null,
    kakaoMap: encodedText ? `https://map.kakao.com/link/search/${encodedText}` : null,
    geoUri: hasCoords
      ? `geo:${loc.location_lat},${loc.location_lng}?q=${loc.location_lat},${loc.location_lng}(${encodedLabel})`
      : null,
    customUrl,
  };
}
