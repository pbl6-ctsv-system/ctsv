import assert from 'node:assert/strict'

// Continue the single D6 faculty draft. Keep all workflow state and audit under the API.
export async function consolidate({send,session,json,check,grant,csrf}){
  const head=await session('D4CB01')
  const staff=await grant('SHCN')
  const faculty='/api/shcn/khoa/phan-cong'
  const root='/api/shcn/phan-cong-tong-hop'
  const year='2026-2027', term='2610', note='D6 synthetic consolidation'
  const get=async (path,who=staff)=>json(await send(path,'GET',who))
  const post=async (path,body,who=staff)=>send(path,'POST',
    {...who,...csrf,'content-type':'application/json'},JSON.stringify(body))
  const assignments=await get(faculty+'?maKhoa=D4DV01&namHoc='+year,head)
  assert.equal(assignments.totalElements,1)
  const path=faculty+'/'+assignments.items[0].id
  const prior=await get(path,head)
  assert(prior.maKhoa==='D4DV01' && prior.namHoc===year && prior.cacPhanCong.length===1)
  const row=prior.cacPhanCong[0]
  assert(row.maLop==='D4LOP01' && row.maGiaoVien==='D4CB01' && row.ghiChu==='D6 synthetic')
  const lists=await get(root+'?namHoc='+year)
  assert(lists.capabilities.canPrepare && lists.totalElements<=1)
  if(prior.trangThai==='NHAP'){
    check(await post(path+'/gui-chuyen-vien',{expectedVersion:prior.version},head),200)
  }
  assert.equal((await get(path,head)).trangThai,'DA_GUI_CHUYEN_VIEN')
  console.log('D6 SHCN D4DV01 sent to specialist')
  const progress=await get(root+'/tinh-hinh-khoa?namHoc='+year+'&maHocKy='+term)
  console.log('Faculty and class coverage',progress.soKhoaDaGui,progress.tongSoKhoaCoLop,
    progress.soLopDaPhanCong,progress.tongSoLopToanTruong)
  assert(progress.cacKhoa.some(f=>f.maKhoa==='D4DV01' && f.daGui))
  const id=lists.items[0]?.id??JSON.parse(check(await post(root,
    {namHoc:year,maHocKy:term,ghiChu:note}),201).body).id
  const summary=root+'/'+id
  let detail=await get(summary)
  assert(detail.ghiChu===note && detail.maHocKy===term && detail.namHoc===year)
  const command=()=>({expectedVersion:detail.version})
  if(detail.trangThai==='NHAP' && progress.soKhoaDaGui>detail.soKhoaDaGom){
    detail=json(await post(summary+'/dong-bo-khoa',command()))
  }
  const lines=await get(summary+'/chi-tiet-lop')
  assert(lines.items.some(l=>l.maKhoa==='D4DV01' && l.maLop==='D4LOP01' && l.maGiaoVien==='D4CB01'))
  if(detail.trangThai==='NHAP'){
    if(!detail.duDieuKienTrinh){
      const rejected=check(await post(summary+'/xem-truoc-pdf',command()),409)
      assert(rejected.body.includes('SHCN_CHUA_DU_100_PHAN_TRAM_LOP_TOAN_TRUONG'))
      assert.equal((await get(summary)).version,detail.version)
      console.log('Incomplete SHCN coverage, PDF blocked 409, draft unchanged')
      return
    }
    if(!detail.tepGoc?.ready) detail=json(await post(summary+'/xem-truoc-pdf',command()))
    assert(detail.tepGoc?.ready && detail.tepGoc.kichThuoc>0)
    detail=json(await post(summary+'/trinh-pho-phong',command()))
  }
  assert.equal(detail.trangThai,'CHO_PHO_PHONG_XAC_NHAN')
  console.log('SHCN PDF ready, submitted to deputy')
}
