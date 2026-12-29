/** Only addresses inside a home network, so the website can never be used to send people elsewhere. */
export function isHomeAddress(address) {
  const m = /^http:\/\/(\d{1,3})\.(\d{1,3})\.(\d{1,3})\.(\d{1,3}):(\d{4})$/.exec(address);
  if (!m) return false;
  const [a, b, c, d, port] = m.slice(1).map(Number);
  if (Math.max(a, b, c, d) > 255 || port < 8765 || port > 8775) return false;
  return a === 10 || (a === 192 && b === 168) || (a === 172 && b >= 16 && b <= 31);
}
