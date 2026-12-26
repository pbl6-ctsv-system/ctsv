import { useRef, useState } from 'react';
import { StatePanel } from '../../../shared/ui/kit';
import type { AuthClient } from '../../../shared/types/api';
import type { Lifecycle } from '../api/personal';
import { isId } from '../api/codec';
import { PersonalOverview, pageUrl } from './PersonalOverview';
import { PersonalBallot } from './PersonalBallot';

type Props = { client: AuthClient; currentUrl: string; historyOnly: boolean; canRead: boolean; onNavigate: (url: string) => void };

export function PersonalPage({ client, currentUrl, historyOnly, canRead, onNavigate }: Props) {
  const [year,setYear] = useState('');
  const [half,setHalf] = useState('');
  const scroll = useRef(0);
  const params = new URL(currentUrl, window.location.origin).searchParams;
  const lifecycle: Lifecycle = historyOnly || params.get('roundLifecycle') === 'HISTORY' ? 'HISTORY' : 'ACTIVE';
  const requested = Number(params.get('page'));
  const page = Number.isInteger(requested) && requested >= 0 && requested <= 2147483647 ? requested : 0;
  const size = [20, 50, 100].includes(Number(params.get('size'))) ? Number(params.get('size')) : 20;
  const id = params.get('ballotId');
  if (!canRead) return <StatePanel
    empty
    emptyTitle="Bạn không có quyền đọc phiếu cá nhân"
    emptyMessage="Nội dung phiếu đã được dọn khỏi màn hình." />;
  if (id && !isId(id)) return <StatePanel empty emptyTitle="Mã phiếu không hợp lệ" />;
  return id ? <PersonalBallot
    key={`${client.sessionGeneration()}:${id}`}
    client={client}
    id={id}
    back={pageUrl(lifecycle, page, size)}
    onNavigate={onNavigate} />
    : <PersonalOverview
      year={year} half={half} setYear={setYear} setHalf={setHalf} scroll={scroll}
      client={client}
      lifecycle={lifecycle}
      page={page}
      size={size}
      historyOnly={historyOnly}
      onNavigate={onNavigate} />;
}
