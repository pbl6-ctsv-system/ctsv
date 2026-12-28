import type { MinutesRecommendation } from '../../types/class-minutes';
import { Button, Textarea } from '../../ui';
import styles from '../../pages/ClassMinutes.module.css';

export function MinutesRecommendationsEditor({
  title,
  group,
  items,
  readOnly,
  disabled,
  errors,
  onChange,
}: {
  title: string;
  group: string;
  items: MinutesRecommendation[];
  readOnly: boolean;
  disabled: boolean;
  errors: Record<string, string>;
  onChange: (items: MinutesRecommendation[]) => void;
}) {
  return (
    <section className={styles.section} aria-label={title}>
      <div className={styles.sectionHeading}>
        <h3>{title}</h3>
        {!readOnly && (
          <Button
            size="sm"
            disabled={disabled}
            onClick={() => onChange([...items, { id: null, noiDung: '' }])}
          >
            Thêm kiến nghị
          </Button>
        )}
      </div>
      {items.length === 0 ? (
        <p className={styles.muted}>Chưa có kiến nghị.</p>
      ) : (
        items.map((item, index) => (
          <div className={styles.recommendationItem} key={item.id ?? `new-${index}`}>
            {readOnly ? (
              <p className={styles.prose}>
                {index + 1}. {item.noiDung}
              </p>
            ) : (
              <>
                <div className={styles.recommendationHeader}>
                  <span aria-hidden="true">Kiến nghị {index + 1}</span>
                  <div>
                    <small className={styles.muted}>{item.noiDung.length}/4000</small>
                    <Button
                      size="sm"
                      variant="ghost"
                      disabled={disabled}
                      aria-label={`Xóa kiến nghị ${index + 1} trong ${title}`}
                      onClick={() => onChange(items.filter((_, i) => i !== index))}
                    >
                      Xóa
                    </Button>
                  </div>
                </div>
                <Textarea
                  id={`${group}-${index}`}
                  label={`Kiến nghị ${index + 1}`}
                  className={styles.recommendationInput}
                  rows={2}
                  value={item.noiDung}
                  disabled={disabled}
                  maxLength={4000}
                  error={errors[`${group}.${index}`]}
                  onChange={event =>
                    onChange(
                      items.map((row, i) => (i === index ? { ...row, noiDung: event.target.value } : row))
                    )
                  }
                />
              </>
            )}
          </div>
        ))
      )}
    </section>
  );
}
