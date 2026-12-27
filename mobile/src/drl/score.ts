import type {PersonalDetail,PersonalPayload} from './personal';

type Values = Record<string,string>;

export function initialValues(detail:PersonalDetail):Values {
  return Object.fromEntries(detail.scores.map(row=>[row.criterionId,row.selfScore?.replace('.',',') ?? '']));
}

function hundredths(value:string) {
  const [whole,fraction='']=value.split('.');
  return BigInt(whole)*100n+BigInt(fraction.padEnd(2,'0'));
}

function format(tenths:bigint) {
  return String(tenths/10n)+','+String(tenths%10n);
}

function parse(raw:string,maximum:string) {
  const wire=raw.replace(',','.');
  if (!/^[0-9]+(?:\.[0-9]{1,2})?$/.test(wire)) {
    return {error:'Nhập số không âm, tối đa 2 chữ số sau dấu phẩy.'};
  }
  const original=hundredths(wire);
  const limit=hundredths(maximum);
  const tenths=(original+5n)/10n;
  if (original>limit || tenths*10n>limit) {
    return {error:'Không vượt quá '+maximum.replace('.',',')+' điểm, kể cả sau khi làm tròn.'};
  }
  return {tenths};
}

export function displayScore(raw:string,maximum:string):string {
  if (!raw) return '';
  const value=parse(raw,maximum);
  return value.tenths===undefined ? raw : format(value.tenths);
}

export function evaluate(detail:PersonalDetail,values:Values) {
  const payload:PersonalPayload={scores:[]};
  const groupTotals:Values={};
  const errors:Values={};
  let total=0n;
  let empty=0;
  for (const group of detail.form.groups) {
    let sum=0n;
    let valid=true;
    for (const row of group.criteria) {
      if (row.kind!=='SCORING') continue;
      const id=row.criterionId;
      const raw=values[id] ?? '';
      // Preserve the original input. Only the server normalizes persisted scores.
      payload.scores.push({criterionId:id,selfScore:raw ? raw.replace(',','.') : null});
      if (!raw) {
        empty++;
        continue;
      }
      const value=parse(raw,row.maxScore!);
      if (value.tenths===undefined) {
        errors[id]=value.error;
        valid=false;
      } else sum+=value.tenths;
    }
    if (valid && sum*10n>hundredths(group.maxScore)) {
      errors['group:'+group.groupId]='Tổng nhóm vượt '+group.maxScore.replace('.',',')+' điểm.';
      valid=false;
    }
    groupTotals[group.groupId]=valid ? format(sum) : '—';
    total+=sum;
  }
  if (!Object.keys(errors).length && total*10n>hundredths(detail.form.maxScore)) {
    errors.ballot='Tổng phiếu vượt '+detail.form.maxScore.replace('.',',')+' điểm.';
  }
  const valid=!Object.keys(errors).length;
  return {payload,total:valid ? format(total) : '—',groupTotals,errors,valid,empty};
}
