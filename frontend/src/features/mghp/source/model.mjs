export function declarationIdentity(context,processId){
 return context.sourceMode==='sis'?{sourceReference:context.sourceReference}:{studyProcessId:processId};
}

const validDay=value=>typeof value==='string'&&/^\d{4}-\d{2}-\d{2}$/.test(value)&&Number.isFinite(Date.parse(value))&&new Date(value).toISOString().slice(0,10)===value;
export function changeStudyDate(resolution,key,value){
 if(!['studyingFrom','studyingUntil'].includes(key))return resolution;
 // The visible pair replaces the previous manual bounds in the next assessment;
 // the source observation and previously confirmed snapshots remain unchanged.
 return {...resolution,studyStartedOn:null,studyEndedOn:null,[key]:value||null};
}
export function trainingWindow(source,resolution,term){
 if(!source)return null;
 const from=term?.startDate??term?.startsOn??term?.starts;
 const to=term?.endDate??term?.endsOn??term?.ends;
 if(!resolution&&source.studyStatus==='DANG_HOC'&&source.semesterId===source.statusSemesterId&&source.program&&!source.endSemesterId&&!source.issues?.some(issue=>['CLASS_PROGRAM_DIFFERS','STUDY_STATUS_REQUIRES_VERIFICATION','MULTIPLE_SEMESTER_ACADEMIC_RECORDS'].includes(issue))){
  if(![from,to,source.admissionDate].every(validDay))return null;
  const lower=from>source.admissionDate?from:source.admissionDate;
  return lower<=to?{from:lower,to}:null;
 }
 if(!resolution)return null;
 const start=resolution.studyStartedOn;
 if(![from,to,resolution.studyingFrom,resolution.studyingUntil].every(validDay))return null;
 if(start&&!validDay(start))return null;
 if(resolution.studyEndedOn&&!validDay(resolution.studyEndedOn))return null;
 if(from>to||resolution.studyingFrom>resolution.studyingUntil||start&&resolution.studyEndedOn&&start>resolution.studyEndedOn)return null;
 const lower=[from,resolution.studyingFrom,...(start?[start]:[])].sort().at(-1);
 const upper=[to,resolution.studyingUntil,...(resolution.studyEndedOn?[resolution.studyEndedOn]:[])].sort()[0];
 return lower<=upper?{from:lower,to:upper}:null;
}
