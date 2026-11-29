export const $ = (id) => document.getElementById(id);
export const escape = (value) => String(value ?? '').replace(/[&<>"']/g, c => ({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
export const time = (value) => value == null ? '—' : `${String(Math.floor(value / 60)).padStart(2,'0')}:${String(Math.floor(value % 60)).padStart(2,'0')}`;
export const direction = (value) => value === 'HCM_TU' ? 'HCM → Tân Uyên' : 'Tân Uyên → HCM';
export const roleNames = {LECTURER:'Giảng viên',STAFF:'Nhân viên',PRIORITY_STUDENT:'Sinh viên ưu tiên',STUDENT:'Sinh viên'};
export const methodNames = {fixed:'Lịch cố định',once:'Tối ưu một lần',greedy:'Điều phối phản ứng',rolling:'Rolling Horizon'};
export function download(name, value) {
  const blob = new Blob([JSON.stringify(value,null,2)],{type:'application/json;charset=utf-8'});
  const url = URL.createObjectURL(blob); const a = document.createElement('a'); a.href=url; a.download=name; a.click();
  setTimeout(()=>URL.revokeObjectURL(url),500);
}
export function table(headers, rows) {
  return `<div class="table-scroll"><table><thead><tr>${headers.map(h=>`<th>${h}</th>`).join('')}</tr></thead><tbody>${rows.join('') || `<tr><td colspan="${headers.length}"><div class="empty">Chưa có dữ liệu</div></td></tr>`}</tbody></table></div>`;
}
