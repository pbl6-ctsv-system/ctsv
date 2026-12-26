import type {FeaturePageProps} from '../../../../shared/types/module';
import {KyBienBanPage} from '../../pages/KyBienBanPage';
export function SponsoredSigningPage(props:FeaturePageProps){
 const awards=props.view==='sponsored-awards-signing'||props.view==='sponsored-signing'&&new URLSearchParams(location.search).get('taiLieu')==='danh-sach';
 return <KyBienBanPage key={awards?'tt-awards':'tt-minutes'} {...props} kind={awards?'tt-awards':'tt-minutes'}/>;
}
