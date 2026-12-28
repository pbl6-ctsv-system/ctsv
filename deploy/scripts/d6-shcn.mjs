import assert from 'node:assert/strict'

export async function checkShcnAccess({send,session,json,check}){
  const student=await session('D4SV01')
  const secretary=await session('D4CB02')
  const head=await session('D4CB01')
  const menu=async who=>json(await send('/api/shcn/lich-cua-toi/quyen','GET',who))
  const rights=await menu(secretary)
  assert(rights.vaiTroDongSanSang && rights.baoCaoKhoa && !rights.kyBaoCaoKhoa && !rights.phanCongKhoa,
    'D6 secretary may prepare reports only within the assigned faculty')
  const faculty=await menu(head)
  assert(faculty.vaiTroDongSanSang && faculty.kyBaoCaoKhoa,'D6 faculty head')
  const personal=await menu(student)
  assert(personal.xemLich && !personal.dotSinhHoat && !personal.kyBaoCaoKhoa)
  const schedule=json(await send('/api/shcn/lich-cua-toi','GET',student))
  assert(Array.isArray(schedule.items))
  const rounds='/api/shcn/dot-sinh-hoat'
  check(await send(rounds,'GET',student),403)
  check(await send(rounds,'GET',secretary),403)
  console.log('SHCN head, temporary secretary, student schedule and two 403 denials OK')
  const scope='/api/shcn/khoa/pham-vi'
  const faculties=check(await send(scope,'GET',head),200)
  assert(faculties.body.includes('D4DV01') && !faculties.body.includes('D4DV02'))
  check(await send(scope,'GET',secretary),403)
  const classes=check(await send('/api/shcn/khoa/lop?maKhoa=D4DV01','GET',head),200)
  assert(classes.body.includes('D4LOP01') && !classes.body.includes('D4LOP02'))
  console.log('SHCN faculty and class scope OK')
  return {head,menu,rounds}
}

export async function shcn({send,session,json,check,grant,csrf}){
  const {menu,rounds}=await checkShcnAccess({send,session,json,check})
  const staff=await grant('SHCN')
  assert((await menu(staff)).dotSinhHoat)
  const result=check(await send(rounds,'GET',staff),200)
  assert.equal(result.headers['x-shcn-can-prepare'],'true')
  console.log('SHCN cv_ctsv round list and preparation permission OK')
  const draft={maHocKy:'2610',tenDot:'D6 SHCN',doiTuongApDung:[
    {loaiDoiTuong:'LOP',maDoiTuong:'D4LOP01',hinhThuc:'ONLINE',tuNgay:'2027-01-04',denNgay:'2027-01-04'}]}
  const rejected=check(await send(rounds,'POST',{...staff,...csrf,'content-type':'application/json'},JSON.stringify(draft)),409)
  assert(rejected.body.includes('SHCN_CHUA_CO_PHAN_CONG_HIEU_LUC'))
  console.log('SHCN missing active assignment 409')
}
