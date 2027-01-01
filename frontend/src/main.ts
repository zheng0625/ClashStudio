import { createApp } from 'vue'
import { initializeTheme } from './theme'
import { initializeLanguage } from './i18n'
const tray=new URLSearchParams(location.search).has('tray')
if(tray)document.documentElement.classList.add('tray-surface')
else{
  const android=!!window.ClashAndroid||location.hostname==='appassets.androidplatform.net'||/Android/i.test(navigator.userAgent)
  initializeTheme(android)
  if(android)void import('./background').then(({initializeBackground})=>initializeBackground())
}
void initializeLanguage()
async function mount(){
  // Keep the secondary WebView independent of the desktop component tree and CSS.
  if(tray){
    const {default:TrayMenu}=await import('./TrayMenu.vue')
    createApp(TrayMenu).mount('#app')
    return
  }
  const desktop='__TAURI_INTERNALS__' in window&&!window.ClashAndroid&&!/Android/i.test(navigator.userAgent)
  const [{default:BootApp}]=await Promise.all([import('./BootApp.vue'),desktop?import('./native-styles'):Promise.all([import('./client-styles'),import('./mobile-tier')])])
  createApp(BootApp).mount('#app')
}
void mount()
