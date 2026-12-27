// Rede do processo principal: JSON com tempo limite e memória curta.
class HttpError extends Error {}

function makeHttp(fetchFn, { version = '2' } = {}) {
  const memory = new Map();
  async function json(url, { timeout = 15000, ttl = 0, headers = {}, method = 'GET', body } = {}) {
    const key = method + url;
    const hit = memory.get(key);
    if (ttl && hit && Date.now() - hit.at < ttl) return hit.value;
    const ctl = new AbortController();
    const t = setTimeout(() => ctl.abort(), timeout);
    try {
      const r = await fetchFn(url, { method, body, signal: ctl.signal, headers: { 'User-Agent': `Moonlight/${version}`, Accept: 'application/json', ...headers } });
      if (!r.ok) throw new HttpError(r.status === 404 ? 'não encontrado' : `o servidor respondeu ${r.status}`);
      const text = await r.text();
      let value;
      try { value = JSON.parse(text); } catch { throw new HttpError('a resposta não é válida'); }
      if (ttl) { memory.set(key, { at: Date.now(), value }); if (memory.size > 400) memory.delete(memory.keys().next().value); }
      return value;
    } catch (e) {
      if (e instanceof HttpError) throw e;
      throw new HttpError(ctl.signal.aborted ? 'demorou demais para responder' : 'sem conexão com esse endereço');
    } finally { clearTimeout(t); }
  }
  return { json, clear: () => memory.clear() };
}
module.exports = { makeHttp, HttpError };
