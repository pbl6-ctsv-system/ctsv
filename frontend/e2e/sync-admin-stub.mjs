import assert from 'node:assert/strict';

// Synthetic SYNC-07 HTTP responses. No data from a running service.
const base = '/api/ctsv/nen-tang/quan-tri/dong-bo';
const latest = '7ac29f16-471e-47b5-9c71-d72f680ff3c0';
const previous = 'c637bd82-1711-44c0-a427-9cf8d45a3dc0';
const epoch = 'e804c92b-28e4-44d2-9dc5-48d4f69960cb';
const domains = {
  CATALOG_ORG: 'units ethnicities nationalities localities plans cohorts national-majors reference-values',
  PROFILES_CLASSES: 'staff programs classes students class-advisors class-officers class-merges',
  ACADEMIC_RESULTS: 'courses course-sections curriculum-items academic-results conduct-class-assignments course-results tuition-paid-lines tuition-due-lines',
  FACILITIES: 'rooms room-usage room-locks room-lock-details',
};
const dependencies = {
  staff: 'units', programs: 'units plans national-majors',
  classes: 'units cohorts programs', students: 'units ethnicities nationalities localities plans cohorts programs classes',
  'class-advisors': 'classes plans staff', 'class-officers': 'classes plans students', 'class-merges': 'plans classes',
  'course-sections': 'plans staff courses',
  'curriculum-items': 'courses', 'academic-results': 'programs plans students',
  'conduct-class-assignments': 'plans classes students', 'course-results': 'plans courses students',
  'tuition-paid-lines': 'plans students', 'tuition-due-lines': 'plans students',
};
const at = (i) => new Date(Date.UTC(2026,11,12,2,34,i*16)).toISOString();
export function fixture() {
  const resources = Object.entries(domains).flatMap(([domain, slugs]) =>
    slugs.split(' ').map(resource => ({ domain, resource }))
  ).map(({domain,resource},i) => {
    const dirty = resource === 'class-advisors', missing = resource === 'class-officers';
    return {
      resource, domain, dagOrder:i+1, parents:dependencies[resource]?.split(' ') ?? [],
      status:dirty ? 'ACTION_REQUIRED' : missing ? 'TRANSIENT_ERROR' : 'READY',
      sourceOpened:true, activeGroupId:null, readEligible: !dirty && !missing, dirty,
      readIneligibleReason:dirty ? 'SYNC_DATA_INCONSISTENT' : missing ? 'SYNC_BASELINE_REQUIRED' : null,
      checkpoint:missing ? null : {sourceEpoch:epoch,ctVersion:2058,lastSuccessAt:at(dirty?-3750:i)},
      lastMode:missing ? null : i%3 ? 'full':'incremental', presentCount:missing?0:57+i*127, absentCount:missing?0:i%4,
      lastError:dirty || missing ? {groupId:latest,occurredAt:at(i),errorCode:dirty?'PARENT_MISSING':'EXPORT_EXPIRED',
        errorDetail:dirty?'Thiếu dữ liệu cha cần thiết từ Đào tạo.':'Phiên xuất đã hết hạn.'} : null,
    };
  });
  const source = { configured:true,active:true,sourceId:'9007199254740993',sourceCode:'SIS',sourceName:'Đào tạo' };
  const readiness = {totalCount:27,readyCount:25,dirtyCount:1,missingCount:1,runningCount:0,errorCount:2,epochConsistent:true,sourceEpoch:epoch};
  const latestGroup = {
    groupId:latest, parentGroupId:null, scope:'ALL', status:'PARTIAL',
    createdAt:at(0),startedAt:at(0),finishedAt:at(26),
    summary:{total:27,succeeded:25,failed:2,skipped:0,interrupted:0,pending:0,running:0},
  };
  return {source,readiness,resources,latestGroup,activeGroups:[]};
}
function detail(data) {
  return {...data.latestGroup,reason:'Cập nhật dữ liệu học kỳ',triggeredByUserId:'9007199254740993',
    triggeredByName:'Quản trị viên',retryable:true,
    items:data.resources.map((r,i)=>({
      domain:r.domain,resource:r.resource,dagOrder:i+1,status:r.lastError?'FAILED':'SUCCESS',
      processedRows:i+1,runId:r.lastMode?crypto.randomUUID():null,
      startedAt:at(i),finishedAt:at(i+0.5),errorCode:r.lastError?.errorCode??null,errorDetail:r.lastError?.errorDetail??null,
    }))};
}
function history(data, group) {
  const runs=group.items.filter(i=>i.runId).reverse().map(i=>({...i,mode:data.resources[i.dagOrder-1].lastMode,
    groupId:latest,allowedActions:[]}));
  return [...runs,...runs.filter(r=>['staff','class-advisors','classes'].includes(r.resource))
    .map(r=>({...r,groupId:previous,runId:crypto.randomUUID(),startedAt:at(-3900),finishedAt:at(-3899),
      status:'SUCCESS',errorCode:null,errorDetail:null}))];
}
export async function install(page, state) {
  const {data}=state;
  const group=detail(data);
  const runs=history(data,group);
  const groups=new Map([[latest,group],[previous,{...group,groupId:previous,status:'SUCCESS',retryable:false}]]);
  const receipts=new Map();
  state.groups=groups;
  state.finish=group=>{
    group.status='SUCCESS';
    group.finishedAt=at(27);
    group.retryable=false;
    for(const item of group.items){
      Object.assign(item,{status:'SUCCESS',processedRows:41,finishedAt:at(27)});
      const run=runs.find(r=>r.runId===item.runId);
      if(run) Object.assign(run,item);
      const resource=data.resources.find(r=>r.resource===item.resource);
      if(resource.activeGroupId===group.groupId){
        Object.assign(resource,{activeGroupId:null,status:'READY',readEligible:true,readIneligibleReason:null});
        data.readiness.readyCount++;
        data.readiness.runningCount--;
      }
    }
    Object.assign(group.summary,{succeeded:group.items.length,running:0,pending:0});
    data.activeGroups=data.activeGroups.filter(active=>active.groupId!==group.groupId);
  };
  await page.route(url=>url.pathname.startsWith(base),async route=>{
    const req=route.request();
    const url=new URL(req.url());
    const path=url.pathname.slice(base.length);
    state.requests.push(path);
    const post=path==='/goi'||path.endsWith('/chay-lai');
    assert.equal(req.method(),post?'POST':'GET');
    if(state.intercept && await state.intercept(route,path)) return;
    if(path==='/tong-quan') return route.fulfill({json:data});
    if(path==='/luot'){
      const q=url.searchParams;
      state.filter=Object.fromEntries(q);
      const filtered=runs.filter(r=>['resource','groupId','status'].every(k=>!q.has(k)||q.get(k)===r[k]));
      const size=Number(q.get('size')||20), number=Number(q.get('page')||0);
      return route.fulfill({json:{items:filtered.slice(size*number,size*(number+1)),
        page:{size,number,totalElements:filtered.length,totalPages:Math.ceil(filtered.length/size)},allowedActions:[],meta:{}}});
    }
    if(req.method()==='POST'){
      const key=req.headers()['idempotency-key'];
      assert.match(key,/^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/);
      const body=req.postDataJSON();
      state.posts.push({path,key,body});
      if(state.reject) return route.fulfill({status:409,json:{errorCode:state.reject}});
      const replay=receipts.has(key);
      if(!replay){
        const groupId=crypto.randomUUID();
        const parentId=path.split('/')[2]??null;
        const selected=parentId?groups.get(parentId).items.filter(i=>data.resources.some(r=>r.resource===i.resource)
          && ['FAILED','INTERRUPTED','SKIPPED'].includes(i.status))
          :group.items.filter(i=>!body.resources||body.resources.includes(i.resource));
        const items=selected.map((r,i)=>({...r,runId:null,status:i===0?'RUNNING':'PENDING',startedAt:i?null:at(26),
          finishedAt:null,processedRows:0,errorCode:null,errorDetail:null}));
        const running={...group,groupId,parentGroupId:parentId,status:'RUNNING',scope:body.scope??'CUSTOM',reason:body.reason,
          retryable:false,items,createdAt:at(26),startedAt:at(26),finishedAt:null,
          summary:{total:items.length,running:1,pending:items.length-1,succeeded:0,failed:0,interrupted:0,skipped:0}};
        groups.set(groupId,running);
        receipts.set(key,{groupId,scope:running.scope,status:'RUNNING',items});
        data.activeGroups.push(running);
        data.latestGroup=running;
        const first=items[0];
        first.runId=crypto.randomUUID();
        runs.unshift({...first,groupId,mode:'incremental',allowedActions:[]});
        data.resources.forEach(r=>{
          if(items.some(i=>i.resource===r.resource)){
            if(r.readEligible) data.readiness.readyCount--;
            data.readiness.runningCount++;
            Object.assign(r,{activeGroupId:groupId,status:'RUNNING',readEligible:false,readIneligibleReason:'SYNC_IN_PROGRESS'});
          }
        });
      }
      if(state.drop){state.drop=false;return route.abort('failed');}
      const json=receipts.get(key);
      return route.fulfill({status:202,json,headers:{Location:base+'/goi/'+json.groupId,'Idempotency-Replayed':String(replay)}});
    }
    const item=groups.get(path.slice(5));
    if(item) return route.fulfill({json:item});
    return route.fulfill({status:404,json:{errorCode:'NOT_FOUND'}});
  });
}
