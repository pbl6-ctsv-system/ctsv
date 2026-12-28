import { useId, useRef, useState, type ReactNode } from 'react';
import type { MinutesDetail, MinutesDraft, MinutesValue } from '../../types/class-minutes';
import {
  attendanceError,
  canEditMinutes,
  formatSemester,
  minutesSections,
  updateMinutesAttendance,
} from '../../model/class-minutes.mjs';
import { roundDate } from '../../model/round.mjs';
import { Card, Field, Input, Select, Textarea } from '../../ui';
import { MinutesRecommendationsEditor } from './MinutesRecommendationsEditor';
import styles from '../../pages/ClassMinutes.module.css';

function show(value: MinutesValue | undefined) {
  return value === true
    ? 'Có'
    : value === false
      ? 'Không'
      : value == null || value === ''
        ? 'Chưa nhập'
        : String(value);
}

export function MinutesFormPanel({
  detail,
  draft,
  disabled,
  errors,
  submitted = false,
  onChange,
}: {
  detail: MinutesDetail;
  draft: MinutesDraft;
  disabled: boolean;
  errors: Record<string, string>;
  submitted?: boolean;
  onChange: (value: MinutesDraft) => void;
}) {
  const [touchedAttendance, setTouchedAttendance] = useState(false),
    absentEdited = useRef(draft.soSvVangMat != null),
    attendanceId = useId();
  const readOnly = !canEditMinutes(detail),
    facts = detail.thongTinChot,
    attendance = errors.diemDanh || (submitted || touchedAttendance ? attendanceError(draft) : '');
  const info: [string, ReactNode][] = [
    ['Đợt SHCN', facts.tenDot],
    ['Học kỳ', formatSemester(facts.tenHocKy, facts.namHoc)],
    ['Lớp', `${facts.tenLop || facts.maLop}${facts.khoaHoc ? ' · Khóa ' + facts.khoaHoc : ''}`],
    ['Khoa', facts.tenKhoa],
    [
      'GVCN / Lớp trưởng',
      <span className={styles.people}>
        <span>GVCN: {facts.tenGiaoVien || '—'}</span>
        <span>LT: {facts.tenLopTruong || '—'}</span>
      </span>,
    ],
    [
      'Thời gian & Địa điểm',
      `${roundDate(facts.ngayHop)} · Tiết ${facts.tietDau}–${facts.tietCuoi} · ${facts.hinhThuc === 'ONLINE' ? 'Trực tuyến / Ms Teams' : 'Phòng ' + (facts.phongHienThi || facts.maPhong || '—')}`,
    ],
  ];
  function count(key: 'tongSoSv' | 'soSvCoMat' | 'soSvVangMat', text: string) {
    setTouchedAttendance(true);
    const value = text === '' ? null : Number(text);
    if (key === 'soSvVangMat') absentEdited.current = value != null;
    onChange(updateMinutesAttendance(draft, key, value, absentEdited.current));
  }
  function content(section: string, field: string, value: MinutesValue) {
    onChange({
      ...draft,
      noiDung: { ...draft.noiDung, [section]: { ...draft.noiDung[section], [field]: value } },
    });
  }
  return (
    <>
      <Card title="Thông tin buổi sinh hoạt">
        <dl className={styles.facts}>
          {info.map(([label, value]) => (
            <div key={label}>
              <dt>{label}</dt>
              <dd>{value || '—'}</dd>
            </div>
          ))}
        </dl>
      </Card>
      <Card
        title="Nội dung biên bản"
        description={readOnly ? undefined : 'Dấu * là thông tin cần hoàn tất trước khi tạo PDF.'}
      >
        <div className={styles.formBody}>
          <section className={styles.section} aria-label="Điểm danh">
            <h3>Điểm danh</h3>
            <div
              className={styles.attendance}
              role="group"
              aria-label="Số lượng sinh viên"
              aria-describedby={attendance ? attendanceId : undefined}
            >
              {(
                [
                  ['tongSoSv', 'Tổng số SV'],
                  ['soSvCoMat', 'Có mặt'],
                  ['soSvVangMat', 'Vắng mặt'],
                ] as const
              ).map(([key, label]) =>
                readOnly ? (
                  <div key={key}>
                    <strong>{label}</strong>
                    <p>{draft[key] ?? 'Chưa nhập'}</p>
                  </div>
                ) : (
                  <Field key={key} id={`${attendanceId}-${key}`} label={label + ' *'}>
                    <input
                      id={`${attendanceId}-${key}`}
                      className="ds-input"
                      type="number"
                      min={0}
                      max={2147483647}
                      step={1}
                      value={draft[key] ?? ''}
                      disabled={disabled}
                      aria-invalid={attendance ? true : undefined}
                      aria-describedby={attendance ? attendanceId : undefined}
                      onChange={event => count(key, event.target.value)}
                    />
                  </Field>
                )
              )}
            </div>
            {attendance && (
              <p id={attendanceId} role="alert" className={styles.fieldError}>
                {attendance}
              </p>
            )}
          </section>
          {minutesSections(detail).map(section => (
            <section className={styles.section} key={section.maMuc} aria-label={section.tieuDe}>
              <h3>{section.tieuDe}</h3>
              <div className={styles.fields}>
                {section.cauHinhTruong.map(field => {
                  const key = section.maMuc + '.' + field.maTruong,
                    value = draft.noiDung[section.maMuc]?.[field.maTruong],
                    label = field.nhan + (field.batBuoc ? ' *' : ''),
                    locked = readOnly || field.nguonDien === 'HE_THONG';
                  if (locked)
                    return (
                      <div className={styles.readField} key={key}>
                        <strong>{field.nhan}</strong>
                        <p className={styles.prose}>{show(value)}</p>
                      </div>
                    );
                  const common = { label, disabled, error: errors[key] };
                  if (field.kieuDuLieu === 'VAN_BAN')
                    return (
                      <Textarea
                        key={key}
                        {...common}
                        rows={4}
                        value={typeof value === 'string' ? value : ''}
                        onChange={event => content(section.maMuc, field.maTruong, event.target.value)}
                      />
                    );
                  if (field.kieuDuLieu === 'BOOLEAN')
                    return (
                      <Select
                        key={key}
                        {...common}
                        value={value == null ? '' : String(value)}
                        onChange={event =>
                          content(
                            section.maMuc,
                            field.maTruong,
                            event.target.value === '' ? null : event.target.value === 'true'
                          )
                        }
                      >
                        <option value="">Chưa chọn</option>
                        <option value="true">Có</option>
                        <option value="false">Không</option>
                      </Select>
                    );
                  const numeric = field.kieuDuLieu === 'SO_NGUYEN';
                  return (
                    <Input
                      key={key}
                      {...common}
                      type={numeric ? 'number' : field.kieuDuLieu === 'NGAY' ? 'date' : 'text'}
                      step={numeric ? 1 : undefined}
                      min={numeric ? -2147483648 : undefined}
                      max={numeric ? 2147483647 : undefined}
                      value={value == null ? '' : String(value)}
                      onChange={event =>
                        content(
                          section.maMuc,
                          field.maTruong,
                          numeric
                            ? event.target.value === ''
                              ? null
                              : Number(event.target.value)
                            : field.kieuDuLieu === 'NGAY' && !event.target.value
                              ? null
                              : event.target.value
                        )
                      }
                    />
                  );
                })}
              </div>
            </section>
          ))}
          <MinutesRecommendationsEditor
            title="Kiến nghị của Sinh viên"
            group="kienNghiSinhVien"
            items={draft.kienNghiSinhVien}
            readOnly={readOnly}
            disabled={disabled}
            errors={errors}
            onChange={items => onChange({ ...draft, kienNghiSinhVien: items })}
          />
          <MinutesRecommendationsEditor
            title="Kiến nghị của GVCN"
            group="kienNghiGvcn"
            items={draft.kienNghiGvcn}
            readOnly={readOnly}
            disabled={disabled}
            errors={errors}
            onChange={items => onChange({ ...draft, kienNghiGvcn: items })}
          />
        </div>
      </Card>
    </>
  );
}
