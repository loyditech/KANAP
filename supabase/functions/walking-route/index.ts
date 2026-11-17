import { createWalkingRouteHandler } from './handler.mjs';

Deno.serve(createWalkingRouteHandler({
  projectUrl: Deno.env.get('SUPABASE_URL'),
  adminKey: Deno.env.get('SUPABASE_SERVICE_ROLE_KEY'),
  clientKey: Deno.env.get('KANAP_CLIENT_KEY'),
  orsKey: Deno.env.get('ORS_API_KEY'),
  rateSalt: Deno.env.get('KANAP_RATE_SALT'),
}));
