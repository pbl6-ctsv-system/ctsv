import { useEffect, useRef } from 'react';
import { Banner } from '../../ui';

export function RecommendationDialogError({ error }: { error: string }) {
  const ref = useRef<HTMLDivElement>(null);
  useEffect(() => {
    if (error) ref.current?.scrollIntoView({ block: 'nearest' });
  }, [error]);
  return error ? (
    <div ref={ref}>
      <Banner tone="danger" title="Chưa hoàn tất thao tác">
        {error}
      </Banner>
    </div>
  ) : null;
}
