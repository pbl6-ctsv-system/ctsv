import type { AssignmentPosition, ClassScope, FacultyScope, ScopeRef } from '../api/assignments';
import { ApiError } from '../../../shared/auth/auth-client.mjs';
import { errorMessage } from '../../../shared/api/error-message';

export type Scope = ClassScope | FacultyScope;

export function scopeName(row: Scope) {
  if ('classRoundId' in row) return 'Lớp ' + (row.name || row.evaluationClassId);
  const name = row.name?.trim().replace(/^k\.\s+/i, 'Khoa ');
  return name && /^khoa\s/i.test(name) ? name : 'Khoa ' + (name || row.facultyId);
}

export function scopeRef(row: Scope): ScopeRef {
  return 'classRoundId' in row ? { kind: 'class', id: row.classRoundId } : { kind: 'faculty', id: row.facultyRoundId };
}

export function scopeKey(row: Scope) {
  const ref = scopeRef(row);
  return ref.kind + ':' + ref.id;
}

function signingNote(code?: string | null) {
  if (code === 'SIGNED') return 'Đã ký, không thể thay người';
  if (code === 'SIGNING_PENDING') return 'Đang có lượt ký chưa hoàn tất';
  if (code === 'SIGNING_UNVERIFIED') return 'Chưa xác minh được kết quả ký';
}

export function assignmentError(error: unknown) {
  if (error instanceof TypeError || error instanceof DOMException) {
    return 'Không thể kết nối với máy chủ. Hãy kiểm tra kết nối và tải lại.';
  }
  if (error instanceof ApiError) {
    if (error.code === 'DRL_REASSIGNMENT_BLOCKED') {
      const note = signingNote(error.fieldErrors[0]?.code);
      if (note) return note;
    }
    if (error.code.startsWith('SYNC_')) return 'Dữ liệu đào tạo chưa sẵn sàng. Hãy thử lại sau khi đồng bộ.';
    if (error.code.startsWith('DRL_') && error.detail) return error.detail;
  }
  return errorMessage(error);
}

export function positionNote(position: AssignmentPosition) {
  const notes: string[] = [];
  if (position.issue === 'SCOPE_CHANGED') notes.push('Chưa xác minh được Khoa quản lý lớp');
  if (position.issue === 'INVALID') notes.push('Không còn đủ điều kiện');
  if (position.issue === 'MISSING' && !position.suggested) notes.push('Chưa phân công');
  const signing = signingNote(position.blockedBy);
  if (signing) notes.push(signing);
  return notes.length ? notes.join(' · ') : undefined;
}
