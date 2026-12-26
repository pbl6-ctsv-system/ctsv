import type {ApplicationDetail,ApplicationItem} from '../student/types';
import {HocBongStatus} from '../../components/HocBongStatus';
import {APPLICATION_STATUS} from '../student/student-model.mjs';
import styles from './SponsoredProfile.module.css';

export function ProfileIdentity({profile,title,status,submittedAt,compact=false}:{profile:ApplicationDetail['profile'];title:string;status?:ApplicationItem['status'];submittedAt?:string;compact?:boolean}){
 if(compact)return <p className={styles.compactIdentity}><strong>{profile.fullName??profile.mssv}</strong><span>{profile.mssv} · {profile.className??'Chưa có lớp'}</span></p>;
 return <header className={styles.identity}><div className={styles.identityHeading}><div><p>HỒ SƠ HỌC BỔNG TÀI TRỢ</p><h3>{profile.fullName??profile.mssv}</h3><span>{title}</span></div>{status&&<HocBongStatus tone={status==='DA_RUT'?'neutral':'info'}>{APPLICATION_STATUS[status]}</HocBongStatus>}</div>
  <dl className={styles.facts}><div><dt>MSSV</dt><dd>{profile.mssv}</dd></div><div><dt>Lớp</dt><dd>{profile.className??'—'}</dd></div><div><dt>Khoa</dt><dd>{profile.facultyName??'—'}</dd></div>{submittedAt&&<div><dt>Nộp lúc</dt><dd>{new Date(submittedAt).toLocaleString('vi-VN')}</dd></div>}</dl>
 </header>;
}
