export function positionNotices(){
 const mobile=document.querySelector<HTMLElement>('.mobile-navigation')
 if(mobile&&getComputedStyle(mobile).display!=='none'){
  const rect=mobile.getBoundingClientRect(),desk=mobile.closest<HTMLElement>('.desk')
  const vertical=rect.height>rect.width*1.5
  // Native bottom insets are added by mobile.css, so reserve only the dock and its gaps here.
  desk?.style.setProperty('--mobile-nav-height',vertical?'0px':`${Math.ceil(rect.height+26)}px`)
  desk?.style.setProperty('--notice-dock-offset',vertical?'24px':`${Math.ceil(window.innerHeight-rect.top+12)}px`)
  return
 }
 const dock=document.querySelector<HTMLElement>('.liquid-dock-shell')
 if(!dock)return
 const rect=dock.getBoundingClientRect()
 dock.closest<HTMLElement>('.desk')?.style.setProperty('--notice-dock-offset',rect.height>rect.width?'24px':`${Math.ceil(window.innerHeight-rect.top+12)}px`)
}
