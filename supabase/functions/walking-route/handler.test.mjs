import test from 'node:test';
import assert from 'node:assert/strict';
import { createWalkingRouteHandler } from './handler.mjs';

const config = { projectUrl: 'https://example.supabase.co', adminKey: 'test-server-only',
  clientKey: 'sb_publishable_test', orsKey: 'test-provider-only', rateSalt: 'test-rate-salt' };
const payload = { origin: [121.073, 13.785], destination: [121.074, 13.786] };
const fixture = { features: [{ geometry: { type: 'LineString', coordinates: [payload.origin, payload.destination] },
  properties: { summary: { distance: 220, duration: 180 }, segments: [{ steps: [{ instruction: 'Head north', way_points: [0, 1] }] }] } }] };
const request = (body = payload, headers = {}) => new Request('https://example.supabase.co/functions/v1/walking-route', {
  method: 'POST', headers: { apikey: config.clientKey, 'content-type': 'application/json', ...headers }, body: JSON.stringify(body),
});
const response = (body, status = 200) => new Response(JSON.stringify(body), { status });

test('guest request uses walking profile, exact lon/lat, server key, and no user login', async () => {
  const calls = [];
  const handler = createWalkingRouteHandler(config, async (url, options) => {
    calls.push(url);
    if (url.includes('/rpc/')) {
      assert.equal(options.headers.Authorization, 'Bearer test-server-only');
      const body = JSON.parse(options.body);
      assert.match(body.client_hash, /^[a-f0-9]{64}$/);
      assert.deepEqual(Object.keys(body), ['client_hash']);
      return response(true);
    }
    assert.equal(url, 'https://api.openrouteservice.org/v2/directions/foot-walking/geojson');
    assert.equal(options.headers.Authorization, 'test-provider-only');
    assert.deepEqual(JSON.parse(options.body).coordinates, [payload.origin, payload.destination]);
    assert.deepEqual(JSON.parse(options.body).radiuses, [50, 50]);
    return response(fixture);
  });
  const result = await handler(request());
  assert.equal(result.status, 200);
  assert.deepEqual(await result.json(), fixture);
  assert.equal(calls.length, 2);
  assert.equal(result.headers.get('cache-control'), 'no-store');
});
test('rejects wrong app key before any paid request', async () => {
  const handler = createWalkingRouteHandler(config, () => assert.fail('must not fetch'));
  assert.equal((await handler(request(payload, { apikey: 'other' }))).status, 401);
});
test('rejects missing config, wrong method, oversized bodies, invalid coordinates and distant routes', async () => {
  const handler = createWalkingRouteHandler(config, () => assert.fail('must not fetch'));
  assert.equal((await createWalkingRouteHandler({})(request())).status, 503);
  assert.equal((await handler(new Request('https://example.test'))).status, 405);
  assert.equal((await handler(request({ padding: 'x'.repeat(2100) }))).status, 400);
  assert.equal((await handler(request({ origin: [181, 0], destination: [121, 13] }))).status, 400);
  assert.equal((await handler(request({ origin: [0, 0], destination: payload.destination }))).status, 400);
});
test('quota denial fails closed and never reaches routing provider', async () => {
  let calls = 0;
  const handler = createWalkingRouteHandler(config, async () => { calls++; return response(false); });
  assert.equal((await handler(request())).status, 429);
  assert.equal(calls, 1);
});
test('quota database failure never bypasses the budget guard', async () => {
  const handler = createWalkingRouteHandler(config, async () => response({}, 500));
  assert.equal((await handler(request())).status, 503);
});
test('provider authentication errors are not reported as missing walking paths', async () => {
  let calls = 0;
  const handler = createWalkingRouteHandler(config, async () => ++calls === 1 ? response(true) : response({ error: 'secret detail' }, 403));
  const result = await handler(request());
  assert.equal(result.status, 502);
  assert.equal(JSON.stringify(await result.json()).includes('secret detail'), false);
});
test('known no-route errors have a distinct response', async () => {
  let calls = 0;
  const handler = createWalkingRouteHandler(config, async () => ++calls === 1 ? response(true) : response({ error: { code: 2010 } }, 404));
  assert.equal((await handler(request())).status, 422);
});
test('rejects distant snapped endpoints instead of drawing a misleading route', async () => {
  const data = structuredClone(fixture); data.features[0].geometry.coordinates[1] = [121.0, 14.0];
  let calls = 0;
  const handler = createWalkingRouteHandler(config, async () => ++calls === 1 ? response(true) : response(data));
  assert.equal((await handler(request())).status, 502);
});
