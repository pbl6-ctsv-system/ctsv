export async function chooseAcademicYear(page,value){
 await page.getByRole('button',{name:/^Năm học: /}).click();
 const dialog=page.getByRole('dialog',{name:'Chọn năm học',exact:true});
 if(!value){await dialog.getByRole('button',{name:'Tất cả năm học',exact:true}).click();return;}
 const year=Number(value.slice(0,4));
 for(let attempt=0;attempt<1000;attempt++){
  const option=dialog.getByRole('option',{name:value,exact:true});
  if(await option.count()){await option.click();return;}
  const first=Number((await dialog.getByRole('option').first().innerText()).slice(0,4));
  await dialog.getByRole('button',{name:year<first?'Các năm học trước':'Các năm học sau',exact:true}).click();
 }
 throw Error('Requested academic year was not reachable');
}
