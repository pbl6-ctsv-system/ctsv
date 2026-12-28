export const tileGap=12;
export function tileSide(width:number,fontScale:number){
  const columns=width>=350&&fontScale<=1.12?3:2;
  return Math.max(0,Math.floor((width-tileGap*(columns-1))/columns));
}

// Reserve two lines for Vietnamese names. Reduce the decorative icon first.
export function tileContent(side:number,fontScale:number,history:boolean){
  const compact=side<140;
  const captionHeight=history?Math.round(14*Math.min(fontScale,1.3)):0;
  const budget=side-20-captionHeight;
  const lineHeight=Math.min(Math.round((compact?18:21)*fontScale),Math.floor((budget-28)/2));
  const iconSide=Math.min(compact?40:50,budget-2*lineHeight);
  return {lineHeight,iconSide,captionHeight};
}
