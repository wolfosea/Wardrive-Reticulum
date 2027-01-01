// Second address for the map: everything is handled by the wardrive-reticulum worker.
export default { fetch: (request, env) => env.MAP.fetch(request) };
