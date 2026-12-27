import type {FeaturePageProps} from '../../shared/types/module';
import type {ReactNode} from 'react';
import {KkhtRoundsPage} from './pages/KkhtRoundsPage';
import {QuyTacPage} from './quytac/QuyTacPage';
import {NhomCtdtPage} from './pages/NhomCtdtPage';
import {KiemTraPage} from './pages/KiemTraPage';
import {KyBienBanPage} from './pages/KyBienBanPage';
import {KetQuaCongBoPage} from './pages/KetQuaCongBoPage';
import {ThongKePage} from './pages/ThongKePage';
import {BieuMauPage} from './forms/BieuMauPage';
import {NhaTaiTroThongBaoPage} from './sponsorship/NhaTaiTroThongBaoPage';
import {AwardLedgerBookPage} from './sponsorship/review/AwardLedgerBookPage';
import {SponsoredSigningPage} from './sponsorship/council/SponsoredSigningPage';
import {PublicationReportPage} from './sponsorship/publication/PublicationReportPage';
import {SponsoredApplicationsPage} from './sponsorship/SponsoredApplicationsPage';
import styles from './HocBongWorkspace.module.css';
export function HocBongWorkspace(props:FeaturePageProps){
 const content=props.view==='sponsored-publication-report'?<PublicationReportPage {...props}/>:['sponsored-signing','sponsored-minutes-signing','sponsored-awards-signing'].includes(props.view)?<SponsoredSigningPage {...props}/>:props.view==='sponsored-ledger'?<AwardLedgerBookPage {...props}/>:props.view==='sponsored-applications'?<SponsoredApplicationsPage {...props}/>:props.view==='notices'?<NhaTaiTroThongBaoPage {...props}/>:props.view==='forms'?<BieuMauPage {...props}/>:props.view==='statistics'?<ThongKePage {...props}/>:props.view==='publications'?<KetQuaCongBoPage client={props.client}/>:props.view==='awards-signing'?<KyBienBanPage key="awards" {...props} kind="awards"/>:props.view==='signing'?<KyBienBanPage key="minutes" {...props}/>:props.view==='reviews'?<KiemTraPage {...props}/>:props.view==='groups'?<NhomCtdtPage {...props}/>:props.view==='rules'?<QuyTacPage {...props}/>:<KkhtRoundsPage {...props}/>;
 return <HocBongViewport>{content}</HocBongViewport>;
}
/** Personal and management areas own their scroll surface inside the editorial AppShell. */
export function HocBongViewport({children}:{children:ReactNode}){
 return <div data-hb-viewport className={styles.viewport}><div className={styles.canvas}>{children}</div></div>;
}
