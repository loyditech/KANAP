// Coordinates are forwarded only to the walking provider, never logged or stored.
// Publishable keys identify the app; database quotas protect the public endpoint.
const json = (status, body) => new Response(JSON.stringify(body), {
  status, headers: { 'content-type': 'application/json', 'cache-control': 'no-store' },
});
const validPoint = p => Array.isArray(p) && p.length === 2 && p.every(Number.isFinite)
  && Math.abs(p[0]) <= 180 && Math.abs(p[1]) <= 85;
const distance = (a, b) => {
  const rad = v => v * Math.PI / 180;
  const h = Math.sin(rad(b[1] - a[1]) / 2) ** 2 + Math.cos(rad(a[1])) * Math.cos(rad(b[1]))
    * Math.sin(rad(b[0] - a[0]) / 2) ** 2;
  return 6371000 * 2 * Math.asin(Math.sqrt(Math.min(1, Math.max(0, h))));
};
async function limitedText(body, max) {
  if (!body) throw new Error('missing body');
  const reader = body.getReader();
  const chunks = []; let size = 0;
  try {
    while (true) {
      const { value, done } = await reader.read();
      if (done) break;
      size += value.length;
      if (size > max) { await reader.cancel(); throw new Error('body too large'); }
      chunks.push(value);
    }
  } finally { reader.releaseLock(); }
  const bytes = new Uint8Array(size); let offset = 0;
  for (const chunk of chunks) { bytes.set(chunk, offset); offset += chunk.length; }
  return new TextDecoder().decode(bytes);
}
export function createWalkingRouteHandler(config, fetcher = fetch) {
  return async request => {
    if (request.method !== 'POST') return json(405, { error: 'method_not_allowed' });
    if (!config.projectUrl || !config.adminKey || !config.clientKey || !config.orsKey || !config.rateSalt)
      return json(503, { error: 'routing_not_configured' });
    if (request.headers.get('apikey') !== config.clientKey) return json(401, { error: 'invalid_app_key' });
    if (!request.headers.get('content-type')?.startsWith('application/json')) return json(415, { error: 'json_required' });
    let payload;
    try { payload = JSON.parse(await limitedText(request.body, 2048)); }
    catch { return json(400, { error: 'invalid_body' }); }
    if (!validPoint(payload?.origin) || !validPoint(payload?.destination) || distance(payload.origin, payload.destination) > 10000)
      return json(400, { error: 'invalid_walking_area' });
    try {
      const ip = request.headers.get('x-forwarded-for')?.split(',')[0]?.trim().slice(0, 100) || 'unknown';
      const digest = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(config.rateSalt + ip));
      const bucket = Array.from(new Uint8Array(digest), b => b.toString(16).padStart(2, '0')).join('');
      const quota = await fetcher(config.projectUrl + '/rest/v1/rpc/take_walking_route_quota', {
        method: 'POST', headers: { apikey: config.adminKey, Authorization: 'Bearer ' + config.adminKey,
          'content-type': 'application/json' },
        body: JSON.stringify({ client_hash: bucket }), signal: AbortSignal.timeout(5000),
      });
      if (!quota.ok) return json(503, { error: 'quota_unavailable' });
      if (await quota.json() !== true) return json(429, { error: 'route_limit_reached' });
      const upstream = await fetcher('https://api.openrouteservice.org/v2/directions/foot-walking/geojson', {
        method: 'POST', headers: { Authorization: config.orsKey, 'content-type': 'application/json' },
        body: JSON.stringify({ coordinates: [payload.origin, payload.destination], instructions: true,
          instructions_format: 'text', language: 'en', units: 'm', radiuses: [50, 50] }),
        signal: AbortSignal.timeout(18000),
      });
      if (upstream.status === 429) return json(429, { error: 'route_limit_reached' });
      if (!upstream.ok) {
        // Surface known ORS no-route / unsnappable-point errors, not authentication failures.
        let code;
        try { code = JSON.parse(await limitedText(upstream.body, 16384))?.error?.code; } catch { /* generic error */ }
        return [2009, 2010].includes(code) ? json(422, { error: 'no_walking_route' }) : json(502, { error: 'provider_unavailable' });
      }
      const data = JSON.parse(await limitedText(upstream.body, 4000000));
      const feature = data?.features?.[0];
      const coordinates = feature?.geometry?.coordinates;
      const summary = feature?.properties?.summary;
      if (feature?.geometry?.type !== 'LineString' || !Array.isArray(coordinates) || coordinates.length < 2 ||
          coordinates.length > 50000 || !coordinates.every(validPoint) ||
          distance(coordinates[0], payload.origin) > 75 || distance(coordinates.at(-1), payload.destination) > 75 ||
          !Number.isFinite(summary?.distance) || summary.distance < 1 || summary.distance > 20000 ||
          !Number.isFinite(summary?.duration) || summary.duration < 1 || summary.duration > 86400)
        return json(502, { error: 'invalid_provider_route' });
      return json(200, data);
    } catch { return json(502, { error: 'routing_unavailable' }); }
  };
}
