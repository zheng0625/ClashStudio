// The native window can be minimized before Chromium sends visibilitychange.
export function inactive(){
  return document.hidden || !!(globalThis as typeof globalThis & {__studioIdle?:boolean}).__studioIdle
}
