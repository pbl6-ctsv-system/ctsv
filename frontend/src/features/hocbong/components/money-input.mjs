// Presentation drafts only. Existing API/domain validators still decide whether an amount is valid.
export const isMoneyDraft=(value,fractional=false)=>(fractional?/^-?\d*(?:\.\d*)?$/:/^-?\d*$/).test(value);
export function formatMoneyInput(value,fractional=false){
 if(!isMoneyDraft(value,fractional))return value;
 const [whole,fraction]=value.split('.');return whole.replace(/\B(?=(\d{3})+(?!\d))/g,'.')+(fraction===undefined?'':','+fraction);
}
export function parseMoneyInput(text,fractional=false,repairGrouping=false){
 const grouped=fractional?/^-?(?:\d+|\d{1,3}(?:\.\d{3})+)(?:,\d*)?$/:/^-?(?:\d+|\d{1,3}(?:\.\d{3})+)$/;
 const editing=fractional?/^-?[\d.]*(?:,\d*)?$/:/^-?[\d.]*$/;
 if(grouped.test(text)||repairGrouping&&editing.test(text))return text.replaceAll('.','').replace(',','.');
 // Keep canonical decimal pastes and invalid text intact; never coerce them into another amount.
 return text;
}
