const fs = require('node:fs');
const path = require('node:path');
const [action, target] = process.argv.slice(2);
if (!['analyze', 'lock-baseline'].includes(action) || !target) throw new Error('Usage: node Analyze-MghpK6.cjs analyze|lock-baseline D:/ctsv-test-artifacts/mghp/...');
const resolved = path.resolve(target);
if (!resolved.toLowerCase().startsWith('d:\\ctsv-test-artifacts\\mghp\\')) throw new Error('Unapproved artifact location');
function csvLine(line) {
  const values = []; let field = ''; let quoted = false;
  for (let index=0; index<line.length; index++) {
    const c=line[index];
    if(c==='"') { if(quoted && line[index+1]==='"') { field+='"';index++; } else quoted=!quoted; }
    else if(c===',' && !quoted) { values.push(field);field=''; }
    else field+=c;
  }
  values.push(field.replace(/\r$/,'')); return values;
}
function percentile(values,p) {
  if(!values.length) return null;
  const sorted=[...values].sort((a,b)=>a-b); const at=(sorted.length-1)*p; const lower=Math.floor(at);
  return sorted[lower]+(sorted[Math.ceil(at)]-sorted[lower])*(at-lower);
}
function summarize(values) { return {count:values.length,p95:percentile(values,.95),max:values.length?Math.max(...values):null,mean:values.length?values.reduce((a,b)=>a+b,0)/values.length:null}; }
function analyze(directory) {
  const ready=JSON.parse(fs.readFileSync(path.join(directory,'ready.json'),'utf8'));
  const execution=JSON.parse(fs.readFileSync(path.join(directory,'execution.json'),'utf8'));
  const lines=fs.readFileSync(path.join(directory,'metrics.csv'),'utf8').trim().split('\n');
  const columns=csvLine(lines.shift()); const index=Object.fromEntries(columns.map((name,i)=>[name,i]));
  const samples=[];const uploadAttemptDurations={};let started=null;let httpCount=0;
  for(const line of lines) {
    const cells=csvLine(line); const metric=cells[index.metric_name]; const value=Number(cells[index.metric_value]);
    if(metric==='mghp_wall_clock') started=value/1000;
    if(metric==='http_reqs') httpCount+=value;
    if(metric==='http_req_duration' && cells[index.name]==='POST evidence PDF') {
      (uploadAttemptDurations[cells[index.status]]??=[]).push(value);
    }
    if(!['mghp_latency','mghp_requests','mghp_successful_requests','mghp_upload_retries','mghp_unexpected_errors','vus','mghp_business_operations','mghp_registered','mghp_council_completed'].includes(metric)) continue;
    const extra=Object.fromEntries(new URLSearchParams(cells[index.extra_tags]||''));
    samples.push({metric,value,time:Number(cells[index.timestamp]),role:extra.role,stage:extra.stage,kind:extra.kind,operation:extra.operation,phase:extra.phase,name:cells[index.name]});
  }
  if(!started || !samples.length) throw new Error('No fresh executed metric samples; refusing a false performance PASS');
  samples.forEach(sample=>sample.second=sample.time-started);
  const stages={}; const operations={}; const byApi={};
  for(const sample of samples) {
    if(sample.metric==='mghp_business_operations') operations[sample.operation]=(operations[sample.operation]||0)+sample.value;
    if(!sample.stage) continue;
    const stage=stages[sample.stage]??={latencies:{},errors:0,responses:0,requests:0,successfulRequests:0,uploadRetries:0,firstSecond:sample.second,lastSecond:sample.second};
    stage.firstSecond=Math.min(stage.firstSecond,sample.second);stage.lastSecond=Math.max(stage.lastSecond,sample.second);
    if(sample.metric==='mghp_requests') stage.requests+=sample.value;
    if(sample.metric==='mghp_successful_requests') stage.successfulRequests+=sample.value;
    if(sample.metric==='mghp_upload_retries') stage.uploadRetries+=sample.value;
    if(sample.metric==='mghp_unexpected_errors'){stage.responses++;stage.errors+=sample.value;}
    if(sample.metric==='mghp_latency') {
      (stage.latencies[sample.role+'_'+sample.kind]??=[]).push(sample.value);
      (byApi[sample.stage+' | '+sample.role+' | '+sample.kind+' | '+sample.name]??=[]).push(sample.value);
    }
  }
  for(const [key,value] of Object.entries(byApi)) byApi[key]=summarize(value);
  const durations={baseline:execution.loadWindowSeconds,stress_25:120,stress_50:120,stress_ramp100:120,stress_100:420,stress_down:120,
    spike_ramp100:120,spike_100:120,spike_up:10,spike_200:60,spike_down:10,spike_recovery:220,spike_finish:60};
  for(const [name,value] of Object.entries(stages)) {
    value.unexpectedErrorRate=value.responses?value.errors/value.responses:null;
    value.windowSeconds=durations[name]??Math.max(1,value.lastSecond-value.firstSecond);
    value.observedRps=value.requests/value.windowSeconds;
    value.successfulRps=value.successfulRequests/value.windowSeconds;
    for(const [key,values] of Object.entries(value.latencies)) value.latencies[key]=summarize(values);
  }
  const resourcesPath=path.join(directory,'resources.jsonl');
  const resources=fs.existsSync(resourcesPath)?fs.readFileSync(resourcesPath,'utf8').trim().split('\n').filter(Boolean).map(line=>JSON.parse(line)):[];
  const usable=resources.filter(r=>typeof r.cpuPercent==='number').map(r=>({...r,second:Date.parse(r.utc)/1000-started}));
  const active=usable.filter(r=>r.second>=0 && r.second<=execution.loadWindowSeconds);
  const processUsage=[];
  for(const pid of new Set(active.flatMap(row=>row.processes.map(process=>process.pid)))) {
    const measurements=active.flatMap(row=>row.processes.filter(process=>process.pid===pid));
    processUsage.push({pid,name:measurements[0].name,cpuPercent:summarize(measurements.map(process=>process.cpuPercent)),
      privateMiB:summarize(measurements.map(process=>process.privateBytes/2**20)),
      workingSetMiB:summarize(measurements.map(process=>process.workingSetBytes/2**20)),
      readBytesPerSec:summarize(measurements.map(process=>process.readBytesPerSec)),
      writeBytesPerSec:summarize(measurements.map(process=>process.writeBytesPerSec))});
  }
  const rolling=[];
  for(const item of active) {
    const window=active.filter(r=>r.second<=item.second && r.second>item.second-60);
    if(window.length>=10 && window.at(-1).second-window[0].second>=50) rolling.push({at:item.second,cpu:window.reduce((n,r)=>n+r.cpuPercent,0)/window.length});
  }
  // A ramp-down target does not immediately retire a VU inside an in-flight upload.
  // Start recovery from the measured return to 100 students + one specialist.
  const observedReturnTo101Second=ready.mode==='spike'
    ? samples.find(sample=>sample.metric==='vus' && sample.second>=320 && sample.value<=101)?.second ?? null : null;
  let recoverySeconds=null;let recoveryWindows=0;
  if(ready.mode==='spike' && observedReturnTo101Second!=null) {
    for(let offset=30;offset<=120;offset+=10) {
      const end=observedReturnTo101Second+offset;
      if(end>execution.loadWindowSeconds) break;
      const reads=samples.filter(s=>s.metric==='mghp_latency' && s.kind==='read' && s.second>=end-30 && s.second<=end);
      const errors=samples.filter(s=>s.metric==='mghp_unexpected_errors' && s.second>=end-30 && s.second<=end);
      const machine=active.filter(r=>r.second>=end-30 && r.second<=end);
      const actors=samples.filter(sample=>sample.metric==='vus' && sample.second>=end-30 && sample.second<=end);
      const heldAt100=actors.length>0 && actors.every(sample=>sample.value>=100 && sample.value<=101);
      const observable=reads.length>=10 && errors.length>0 && machine.length>=4 && heldAt100;
      if(observable) recoveryWindows++;
      if(observable && percentile(reads.map(s=>s.value),.95)<=2000 && errors.reduce((n,s)=>n+s.value,0)/errors.length<.01 && machine.every(r=>r.ramPercent<=85) && machine.reduce((n,r)=>n+r.cpuPercent,0)/machine.length<=80) { recoverySeconds=offset;break; }
    }
  }
  const result={mode:ready.mode,database:ready.database,profile:ready.profile,startedUtc:new Date(started*1000).toISOString(),loadWindowSeconds:execution.loadWindowSeconds,
    uploadHttpAttempts:Object.fromEntries(Object.entries(uploadAttemptDurations).map(([status,values])=>[status,summarize(values)])),
    totalObservedSeconds:samples.reduce((maximum,sample)=>Math.max(maximum,sample.second),0),httpRequestsIncludingAuth:httpCount,stages,byApi,operations,recoverySeconds,
    actors:ready.cases.length,recoveryWindows,observedReturnTo101Second,
    observedPeakActiveVus:samples.filter(sample=>sample.metric==='vus' && sample.second>=0 && sample.second<=execution.loadWindowSeconds).reduce((maximum,sample)=>Math.max(maximum,sample.value),0),
    final30sRps:samples.filter(s=>s.metric==='mghp_successful_requests' && s.second>=execution.loadWindowSeconds-30 && s.second<=execution.loadWindowSeconds).reduce((n,s)=>n+s.value,0)/30,
    resources:{samples:active.length,cpuPercent:summarize(active.map(r=>r.cpuPercent)),maximumRolling60sCpu:rolling.length?Math.max(...rolling.map(r=>r.cpu)):null,
      ramPercent:summarize(active.map(r=>r.ramPercent)),minimumCFreeGiB:active.length?Math.min(...active.map(r=>r.cFreeBytes))/2**30:null,
      diskReadMs:summarize(active.filter(r=>Number.isFinite(r.diskReadMs) && r.diskReadMs>=0).map(r=>r.diskReadMs)),
      diskWriteMs:summarize(active.filter(r=>Number.isFinite(r.diskWriteMs) && r.diskWriteMs>=0).map(r=>r.diskWriteMs)),
      invalidDiskSamples:active.filter(r=>r.diskCounterReset || (r.diskReadMs!=null && r.diskReadMs<0) || (r.diskWriteMs!=null && r.diskWriteMs<0)).length,
      processes:[...new Set(active.flatMap(r=>r.processes.map(p=>p.name)))],processUsage,counterErrors:resources.filter(r=>r.state==='COUNTER_UNAVAILABLE')},
    limitations:['Closed workload with think time; observed RPS is not maximum server capacity.',
      'CPU/RAM/disk belong to the shared local machine; other processes can affect them.',
      'A stage/API with zero samples is NOT VERIFIED, not PASS.',
      'Council/seal commands are finite operations; report their actual latency separately.',
      'Logical upload latency includes retries for completed uploads; cancelled or still-pending operations are censored and must be read with interrupted iterations and the file ledger.',
      'Native HTTP totals include authentication and HARNESS lease calls; business RPS excludes both.',
      'Stage tags follow planned time boundaries. Actual spike recovery starts only when measured VUs return to at most 101 and requires holding about 100 student actors.']};
  const gates=[];
  function gate(name,passed,actual,expected) { gates.push({name,state:passed==null?'NOT VERIFIED':passed?'PASS':'FAIL',actual,expected}); }
  const required=ready.mode==='stress'?[['stress_100',2000,3000,20000,.01]]:ready.mode==='spike'?[['spike_200',5000,8000,30000,.02],['spike_recovery',2000,3000,20000,.01]]:[];
  for(const [stage,read,write,upload,errorLimit] of required) {
    const measured=stages[stage];
    for(const [kind,limit] of [['read',read],['write',write],['upload',upload]]) {
      const values=samples.filter(s=>s.stage===stage && s.metric==='mghp_latency' && s.kind===kind).map(s=>s.value);
      const p95=percentile(values,.95);
      gate(stage+' '+kind+' p95',values.length?p95<=limit:null,{p95,count:values.length},limit);
    }
    gate(stage+' error rate',measured?.responses?measured.unexpectedErrorRate<errorLimit:null,measured?.unexpectedErrorRate,errorLimit);
  }
  if(['stress','spike'].includes(ready.mode)) {
    gate('observed concurrent actors',result.observedPeakActiveVus?result.observedPeakActiveVus>=(ready.mode==='stress'?101:201):null,result.observedPeakActiveVus,ready.mode==='stress'?101:201);
    const targetPath=path.join(path.dirname(directory),'locked-targets.json');
    const locked=fs.existsSync(targetPath)?JSON.parse(fs.readFileSync(targetPath,'utf8')):null;
    const target=ready.mode==='stress'?locked?.target100Rps:locked?.target200Rps;
    const peak=stages[ready.mode==='stress'?'stress_100':'spike_200'];
    gate('locked useful RPS target',target && peak?peak.successfulRps>=target:null,peak?.successfulRps,target);
    gate('resource sampling coverage',active.length?active.length>=execution.loadWindowSeconds/5*.7:null,active.length,'>=70% expected 5-second samples');
    if(ready.mode==='stress') {
      gate('CPU 60-second average',rolling.length?result.resources.maximumRolling60sCpu<=80:null,result.resources.maximumRolling60sCpu,80);
      gate('RAM active window',active.length?result.resources.ramPercent.max<=85:null,result.resources.ramPercent.max,85);
    }
    else {
      let longest=0;let beginning=null;
      for(const row of active) { if(row.cpuPercent>95){beginning??=row.second;longest=Math.max(longest,row.second-beginning);}else beginning=null; }
      gate('CPU >95% continuous duration',active.length?longest<60:null,longest,'<60 seconds');
      gate('RAM spike window',active.length?result.resources.ramPercent.max<=90:null,result.resources.ramPercent.max,90);
      gate('recovery',recoverySeconds==null?(recoveryWindows>=10?false:null):recoverySeconds<=120,
        recoverySeconds==null && recoveryWindows>=10?'>120 seconds':recoverySeconds,'<=120 seconds, 30-second stable observation');
    }
    gate('C free space',active.length?result.resources.minimumCFreeGiB>=3:null,result.resources.minimumCFreeGiB,'>=3 GiB');
  }
  const dbPath=path.join(directory,'database-results.json');
  if(fs.existsSync(dbPath)) {
    const db=JSON.parse(fs.readFileSync(dbPath,'utf8'));
    const full=ready.cases.length===200;
    gate('persisted registrations',db.registered===ready.cases.length,db.registered,ready.cases.length);
    if(ready.mode!=='baseline-students') {gate('persisted rejected',db.rejected===(full?20:0),db.rejected,full?20:0);gate('persisted confirmed hardcopy',db.confirmedHardcopy===(full?180:9),db.confirmedHardcopy,full?180:9);gate('persisted supplements',db.completedSupplements===ready.cases.filter(c=>c.outcome==='supplement').length,db.completedSupplements,ready.cases.filter(c=>c.outcome==='supplement').length);}
    gate('SIS without study process',db.sisWithoutProcess===ready.cases.length,db.sisWithoutProcess,ready.cases.length);
    gate('no signing in load test',db.signingRequests===0,db.signingRequests,0);
    gate('DB constraints',db.constraintViolations.length===0,db.constraintViolations.length,0);
  }
  else gate('persisted business invariants',null,null,'Fresh DB verification required');
  const runResult=path.join(directory,'result.json');
  if(fs.existsSync(runResult)) {
    const processResult=JSON.parse(fs.readFileSync(runResult,'utf8'));
    gate('k6 process and thresholds',processResult.k6Exit===0,processResult.k6Exit,0);
    gate('backend business assertions',processResult.backendExit===0,processResult.backendExit,0);
  }
  else gate('completed run metadata',null,null,'result.json required');
  result.acceptance={state:gates.some(g=>g.state==='FAIL')?'FAIL':gates.some(g=>g.state==='NOT VERIFIED')?'NOT VERIFIED':'PASS',gates};
  fs.writeFileSync(path.join(directory,'analysis.json'),JSON.stringify(result,null,2));
  console.log(JSON.stringify({mode:ready.mode,profile:ready.profile,stages,operations,recoverySeconds,resourceSamples:active.length,acceptance:result.acceptance},null,2));
  return result;
}
if(action==='analyze') analyze(resolved);
else {
  const directory=path.join(resolved,'k6'); const latest={};
  for(const name of fs.readdirSync(directory).sort()) {
    const folder=path.join(directory,name);const result=path.join(folder,'result.json');
    if(!fs.existsSync(result)) continue;
    const run=JSON.parse(fs.readFileSync(result,'utf8'));
    if(['baseline-students','baseline-staff'].includes(run.mode) && run.k6Exit===0 && run.backendExit===0) latest[run.mode]=folder;
  }
  if(!latest['baseline-students'] || !latest['baseline-staff']) throw new Error('Both role baselines must actually pass before targets are locked');
  const students=analyze(latest['baseline-students']);const staff=analyze(latest['baseline-staff']);
  function steadyRps(folder,role) {
    const analysis=JSON.parse(fs.readFileSync(path.join(folder,'analysis.json'),'utf8'));
    // Conservative paced baseline: 80% of the observed per-student request rate, scaled by actor count.
    return analysis.final30sRps;
  }
  const studentRate=steadyRps(latest['baseline-students'],'student');
  const targets={utc:new Date().toISOString(),studentBaseline:latest['baseline-students'],staffBaseline:latest['baseline-staff'],
    rationale:'80% of final-30-second useful role baseline RPS: student rate divided by its actor count and scaled to 100 or 200, plus one staff rate. Excludes one-off uploads. Minimum throughput for this workload, not maximum capacity.',
    target100Rps:.8*(studentRate/students.actors*100+staff.final30sRps),target200Rps:.8*(studentRate/students.actors*200+staff.final30sRps),
    measuredStudentBaselineRps:studentRate,measuredStaffBaselineRps:staff.final30sRps};
  const output=path.join(directory,'locked-targets.json');
  if(fs.existsSync(output)) throw new Error('Targets already locked; do not change acceptance criteria after seeing stress/spike results');
  fs.writeFileSync(output,JSON.stringify(targets,null,2));console.log(JSON.stringify(targets,null,2));
}
