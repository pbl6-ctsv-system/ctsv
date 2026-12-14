import {useLayoutEffect,useRef,useState,type InputHTMLAttributes} from 'react';
import {formatMoneyInput,isMoneyDraft,parseMoneyInput} from './money-input.mjs';
type Props=Omit<InputHTMLAttributes<HTMLInputElement>,'type'|'value'|'onChange'>&{value:string;onValueChange:(value:string)=>void;fractional?:boolean};
export function MoneyInput({value,onValueChange,fractional=false,maxLength,onKeyDown,...props}:Props){
 const input=useRef<HTMLInputElement>(null),caret=useRef<number|null>(null),[revision,setRevision]=useState(0),display=formatMoneyInput(value,fractional);
 useLayoutEffect(()=>{if(caret.current===null||document.activeElement!==input.current)return;let position=0,count=0;while(position<display.length&&count<caret.current){if(display[position]!=='.')count++;position++;}input.current?.setSelectionRange(position,position);caret.current=null;},[display,revision]);
 return <input {...props} ref={input} data-hb-money-input type="text" inputMode={fractional?'decimal':'numeric'} autoComplete="off" value={display} maxLength={maxLength===undefined?undefined:maxLength+Math.floor((maxLength-1)/3)} onKeyDown={event=>{
  onKeyDown?.(event);if(event.defaultPrevented)return;const element=event.currentTarget,position=element.selectionStart;if(position===null||position!==element.selectionEnd)return;
  if(event.key==='Backspace'&&element.value[position-1]==='.')element.setSelectionRange(position-1,position-1);
  if(event.key==='Delete'&&element.value[position]==='.')element.setSelectionRange(position+1,position+1);
 }} onChange={event=>{
  const element=event.currentTarget,native=event.nativeEvent as InputEvent,position=element.selectionStart??element.value.length;
  let text=element.value;if(fractional&&native.data==='.'&&text[position-1]==='.')text=text.slice(0,position-1)+','+text.slice(position);
  const editing=isMoneyDraft(value,fractional)&&(native.inputType?.startsWith('delete')||native.inputType==='insertText'&&native.data?.length===1&&native.data!=='.');
  const canonical=parseMoneyInput(text,fractional,!!editing),next=formatMoneyInput(canonical,fractional);
  caret.current=text.slice(0,position).replaceAll('.','').length;
  if(fractional&&!text.includes(',')&&canonical.includes('.')&&text.indexOf('.')<position)caret.current++;
  if(next===text)caret.current=text.slice(0,position).replaceAll('.','').length;
  onValueChange(canonical);setRevision(n=>n+1);
 }}/>
}
