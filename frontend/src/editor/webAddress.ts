/** Only these become links. A draft may hold anything typed until the server refuses it. */
export function isWebAddress(url: string): boolean {
  return /^https?:\/\//i.test(url)
}
