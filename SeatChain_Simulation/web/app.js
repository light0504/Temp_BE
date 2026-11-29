import {$,escape as e,time,direction,roleNames,methodNames,table,download} from './format.js';
import {routeMap,groupBars,slotChart} from './charts.js';

let config, defaults, result=null, comparison=null, page=1, frameIndex=0, timer=null, job=null, busy=false;
const fields=['seed','scenario','method','allocation','buses_hcm','buses_tu','seats','demand','travel_minutes','turnaround_minutes','max_delay','horizon_minutes','freeze_minutes','step_minutes','solver_seconds','buffer_percent','fairness_weight','stability_weight','trip_cost','deadhead_cost','delay_rate_percent','breakdown_rate_percent','delay_minutes_max','repair_minutes'];
const clone=x=>structuredClone(x);

function notice(message='') { $('notice').textContent=message; $('notice').hidden=!message; }
function markDirty() { $('dirty').hidden=false; }
function readConfig() {
  const c=clone(config);
  fields.forEach(k=>c[k]=['scenario','method','allocation'].includes(k)?$(k).value:Number($(k).value));
  for(const role of Object.keys(roleNames)) {
    c.weights[role]=Number($('weight-'+role).value);
    c.opening_minutes[role]=Number($('opening-'+role).value);
  }
  return c;
}
function populate(c) {
  config=clone(c); fields.forEach(k=>$(k).value=c[k]);
  $('priority-editor').innerHTML=table(['Đối tượng','Điểm','Mở trước (phút)'],Object.entries(roleNames).map(([role,name])=>`<tr><td>${name}</td><td><input aria-label="Điểm ${name}" id="weight-${role}" type="number" min="1" max="20" value="${e(c.weights[role])}"></td><td><input aria-label="Mở trước ${name}" id="opening-${role}" type="number" min="0" max="600" value="${e(c.opening_minutes[role])}"></td></tr>`));
  $('priority-editor').querySelectorAll('input').forEach(input=>input.addEventListener('change',markDirty));
}
function switchTab(tab) {
  document.querySelectorAll('[data-tab]').forEach(b=>b.classList.toggle('active',b.dataset.tab===tab));
  document.querySelectorAll('.tab-panel').forEach(p=>p.hidden=p.id!=='tab-'+tab);
}
function setBusy(value) {
  busy=value; $('job-panel').hidden=!value;
  $('run-button').disabled=value; $('compare-button').disabled=value;
  $('add-passenger').disabled=value;
  document.querySelectorAll('.sidebar input,.sidebar select,#priority-editor input,#reset-button,#import-button').forEach(el=>el.disabled=value);
}
async function request(path, options) {
  const res=await fetch(path,options); let body;
  try { body=await res.json(); } catch { throw Error('Không đọc được phản hồi.'); }
  if(!res.ok) throw Error(body.message||'Không thực hiện được yêu cầu.');
  return body;
}
async function start(compare=false) {
  if(busy) return;
  pause(); notice(); config=readConfig(); setBusy(true);
  $('job-message').textContent='Đang chuẩn bị'; $('job-progress').value=0;
  try {
    const response=await request(compare?'/api/compare':'/api/runs',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(config)});
    job=response.id;
    while(job) {
      await new Promise(resolve=>setTimeout(resolve,450));
      const row=await request('/api/jobs/'+job);
      $('job-message').textContent=row.message; $('job-progress').value=row.progress;
      if(row.status==='complete') {
        if(compare) {comparison=row.result; renderComparison(); switchTab('analysis');$('export-button').disabled=false;}
        else {result=row.result; comparison=null; page=1; frameIndex=0; render(); switchTab('simulation');}
        $('dirty').hidden=true; job=null;
      } else if(['error','cancelled'].includes(row.status)) {job=null; throw Error(row.message);}
    }
  } catch(err) {notice(err.message); job=null;}
  finally {setBusy(false);}
}
function render() {
  if(!result) return;
  const m=result.metrics;
  $('metrics').innerHTML=[['Được xếp chỗ',m.served],['Chưa được phục vụ',m.unserved],['Chuyến xe',m.trips],['Sử dụng ghế theo chặng',m.utilization+'%'],['Chuyến trễ',m.delayed_trips],['Lần hỏng xe',m.breakdowns]].map(([label,value])=>`<div class="metric"><span>${label}</span><strong>${value}</strong></div>`).join('');
  $('audit').hidden=false; $('audit').textContent='✓ Ràng buộc hợp lệ';
  $('group-bars').classList.remove('empty'); $('group-bars').innerHTML=groupBars(m.groups);
  $('slot-chart').classList.remove('empty'); $('slot-chart').innerHTML=slotChart(result);
  $('timeline').max=result.frames.length-1; $('timeline').disabled=false; $('play-button').disabled=false; $('export-button').disabled=false;
  renderFrame(); renderPassengers(); renderTrips(); renderPriority(); renderDecisions(); renderIncidents(); renderComparison();
}
function renderFrame() {
  if(!result) return;
  const frame=result.frames[frameIndex]; $('clock').textContent=time(frame.time); $('timeline').value=frameIndex;
  $('route-map').innerHTML=routeMap(frame,result);
}
function pause() {if(timer) clearInterval(timer); timer=null; $('play-button').textContent='▶';}
function play() {
  if(!result) return;
  if(timer) return pause();
  if(frameIndex>=result.frames.length-1) frameIndex=0;
  $('play-button').textContent='Ⅱ';
  timer=setInterval(()=>{if(frameIndex>=result.frames.length-1) pause(); else {frameIndex++;renderFrame();}},Number($('speed').value));
}
function renderPassengers() {
  const query=$('passenger-query').value.toLowerCase(),role=$('role-filter').value,status=$('status-filter').value;
  const rows=(result?.requests||[]).filter(r=>(!role||r.role===role)&&(!query||(r.id+' '+r.name).toLowerCase().includes(query))&&(!status||(status==='served'?!!r.trip_id:!r.trip_id)));
  const pages=Math.max(1,Math.ceil(rows.length/10)); page=Math.min(page,pages);
  $('passenger-table').innerHTML=table(['Hành khách','Đối tượng','Điểm','Hành trình','Đăng ký','Kết quả'],rows.slice((page-1)*10,page*10).map(r=>`<tr class="clickable" data-passenger="${r.id}" tabindex="0"><td><strong>${e(r.name)}</strong><small>${r.id}${r.long_term?' · Dài hạn':''}</small></td><td>${roleNames[r.role]}</td><td><span class="score">${r.score}</span></td><td><strong>${direction(r.direction)}</strong><small>Slot ${r.slot} · Chặng ${r.board+1}–${r.alight+1}</small></td><td>${time(r.created_at)}</td><td>${r.trip_id?`<span class="badge">Ghế ${r.seat}</span><small>Đón ${time(r.pickup)}</small>`:'<span class="badge orange-badge">Chưa được xếp</span>'}</td></tr>`)) + `<div class="pagination"><span>${rows.length} hành khách · Trang ${page}/${pages}</span><div><button id="prev-page" ${page===1?'disabled':''}>←</button><button id="next-page" ${page===pages?'disabled':''}>→</button></div></div>`;
  $('prev-page').onclick=()=>{page--;renderPassengers();}; $('next-page').onclick=()=>{page++;renderPassengers();};
  $('passenger-table').querySelectorAll('[data-passenger]').forEach(row=>{row.onclick=()=>passengerDetail(row.dataset.passenger);row.onkeydown=ev=>{if(ev.key==='Enter')row.click();};});
}
function renderTrips() {
  const filter=$('direction-filter').value,rows=(result?.trips||[]).filter(t=>!filter||t.direction===filter);
  $('trip-count').textContent=`${rows.length} chuyến`;
  $('trip-table').innerHTML=table(['Khởi hành','Hành trình','Xe / Tài xế','Lượt khách','Trễ','Sẵn sàng lượt sau'],rows.map(t=>`<tr class="clickable" data-trip="${e(t.id)}" tabindex="0"><td><strong>${time(t.departure)}</strong><small>Slot ${t.slot}</small></td><td><strong>${direction(t.direction)}</strong><small>Đến ${time(t.arrival)}${t.reposition?' · Có chạy rỗng':''}</small></td><td><strong>${t.bus_id}</strong><small>${t.driver_id}</small></td><td>${t.bookings.length}<small>${t.capacity} ghế / chặng</small></td><td>${t.extra_delay||0} phút</td><td>${time(t.ready)}</td></tr>`));
  $('trip-table').querySelectorAll('[data-trip]').forEach(row=>{row.onclick=()=>tripDetail(row.dataset.trip);row.onkeydown=ev=>{if(ev.key==='Enter')row.click();};});
}
function renderPriority() {
  $('priority-results').innerHTML=table(['Đối tượng','Điểm','Yêu cầu','Đã xếp','Tỷ lệ','Chờ thêm TB'],(result?.metrics.groups||[]).map(g=>`<tr><td>${e(g.name)}</td><td><span class="score">${g.score}</span></td><td>${g.total}</td><td>${g.served}</td><td>${g.rate??'—'}${g.rate==null?'':'%'}</td><td>${g.wait??'—'} phút</td></tr>`));
}
function renderDecisions() {
  $('decision-table').innerHTML=table(['Thời điểm','Bộ giải','Đã quan sát','Chuyến xác nhận','Thời gian giải'],(result?.decisions||[]).map(d=>`<tr><td>${time(d.time)}</td><td>${e(d.status)}${d.fallback?` → ${e(d.fallback)}`:''}</td><td>${d.observed??'—'}</td><td>${d.committed}</td><td>${d.seconds.toFixed(3)} s</td></tr>`));
}
function renderIncidents() {
  const incidents=[...(result?.incidents||[])].sort((a,b)=>a.time-b.time);
  $('incident-table').innerHTML=table(['Thời điểm','Xe','Sự cố','Slot','Thời gian','Kết thúc'],incidents.map(i=>`<tr><td>${time(i.time)}</td><td>${e(i.bus_id)}</td><td><span class="badge ${i.type==='BREAKDOWN'?'red-badge':'orange-badge'}">${i.type==='BREAKDOWN'?'Hỏng xe':'Trễ khởi hành'}</span></td><td>${i.slot}</td><td>${i.minutes} phút</td><td>${time(i.until)}</td></tr>`));
}
function renderComparison() {
  if(!comparison) {$('comparison').innerHTML='<div class="empty">Chưa chạy so sánh</div>';return;}
  $('comparison').innerHTML=table(['Phương pháp','Thực thi','Được phục vụ','Chờ thêm','Sử dụng ghế','Chuyến trễ','Hỏng xe','Chạy rỗng','Công bằng Jain','Thời gian tính'],comparison.comparison.map(row=>{const m=row.metrics;const execution=row.fallbacks?.length?(row.fallbacks.includes('FIXED')?'Lịch cố định dự phòng':`CP-SAT + Greedy (${row.fallbacks.length})`):(['fixed','greedy'].includes(row.method)?'—':'CP-SAT');return `<tr><td>${methodNames[row.method]}</td><td>${execution}</td><td>${m.served}/${m.total}</td><td>${m.mean_wait} phút</td><td>${m.utilization}%</td><td>${m.delayed_trips} (${m.observed_delay_rate??0}%)</td><td>${m.breakdowns}</td><td>${m.deadhead_minutes} phút</td><td>${m.jain??'—'}</td><td>${m.runtime_seconds.toFixed(2)} s</td></tr>`;}));
}
function show(title,body) {$('dialog-title').textContent=title;$('dialog-body').innerHTML=body;$('detail-dialog').showModal();}
function detail(label,value) {return `<div class="detail-item"><span>${label}</span><strong>${value}</strong></div>`;}
function passengerDetail(id) {
  const r=result.requests.find(r=>r.id===id),t=result.trips.find(t=>t.id===r.trip_id);
  show(r.name,`<div class="formula">Điểm ưu tiên = ${r.score}</div><div class="detail-grid">${detail('Mã hành khách',r.id)}${detail('Đối tượng',roleNames[r.role])}${detail('Đăng ký',time(r.created_at))}${detail('Hành trình',direction(r.direction))}${detail('Yêu cầu',`Slot ${r.slot} · Chặng ${r.board+1}–${r.alight+1}`)}${detail('Dài hạn',r.long_term?'Có':'Không')}${detail('Phân chỗ',t?`${t.bus_id} · Ghế ${r.seat}`:'Chưa được xếp')}${detail('Đón dự kiến',time(r.pickup))}</div>`);
}
function tripDetail(id) {
 const t=result.trips.find(t=>t.id===id);
 let seats='';
 for(let seat=1;seat<=t.capacity;seat++) {
   seats+=`<div class="seat"><strong>Ghế ${seat}</strong>`;
   for(let leg=0;leg<2;leg++) {
     const booking=t.bookings.find(b=>b.seat===seat&&b.board<=leg&&leg<b.alight),r=booking?result.requests.find(r=>r.id===booking.request_id):null;
     seats+=`<span class="seat-leg ${r?'occupied':''}" title="${r?e(r.name):'Trống'}">${leg+1}–${leg+2} · ${r?r.id:'Trống'}</span>`;
   }
   seats+='</div>';
 }
 show(`Slot ${t.slot} · ${direction(t.direction)}`,`<div class="detail-grid">${detail('Xe / Tài xế',`${t.bus_id} / ${t.driver_id}`)}${detail('Xác nhận lịch',time(t.committed_at))}${detail('Khởi hành / Đến',`${time(t.departure)} / ${time(t.arrival)}`)}${detail('Sẵn sàng lượt sau',time(t.ready))}${detail('Giờ kế hoạch',time(t.scheduled_departure??t.departure))}${detail('Trễ khởi hành',`${t.extra_delay||0} phút`)}${t.reposition?detail('Chạy rỗng',`${t.reposition.origin} → ${t.reposition.destination} · ${time(t.reposition.departure)}–${time(t.reposition.arrival)}`):''}</div><h2>Ghế theo từng chặng</h2><div class="seat-map">${seats}</div>`);
}
function addPassenger() {
 show('Thêm yêu cầu mô phỏng',`<form id="passenger-form"><label>Họ tên<input name="name" maxlength="80" value="Hành khách bổ sung" required></label><div class="two-fields"><label>Đối tượng<select name="role">${Object.entries(roleNames).map(([k,v])=>`<option value="${k}">${v}</option>`).join('')}</select></label><label>Chiều<select name="direction"><option value="HCM_TU">HCM → Tân Uyên</option><option value="TU_HCM">Tân Uyên → HCM</option></select></label><label>Slot<select name="slot">${[1,2,3,4,5,6].map(s=>`<option value="${s}">${s} · ${time(420+(s-1)*120)}</option>`).join('')}</select></label><label>Giờ đăng ký<input name="created" type="time" value="06:00" min="05:30" required></label><label>Điểm đón<select name="board"><option value="0">1 · Cơ sở xuất phát</option><option value="1">2 · Điểm giữa</option></select></label><label>Điểm trả<select name="alight"><option value="2">3 · Cơ sở đích</option><option value="1">2 · Điểm giữa</option></select></label></div><label class="check-label"><input type="checkbox" name="long_term"> Lịch dài hạn của giảng viên</label><div class="form-actions"><button class="button primary" type="submit">Thêm và chạy lại</button></div></form>`);
 $('passenger-form').onsubmit=event=>{
   event.preventDefault();const f=new FormData(event.currentTarget),[hh,mm]=String(f.get('created')).split(':').map(Number);
   const row={name:f.get('name'),role:f.get('role'),direction:f.get('direction'),slot:Number(f.get('slot')),created_at:hh*60+mm,board:Number(f.get('board')),alight:Number(f.get('alight')),long_term:f.get('long_term')==='on'};
   if(row.board>=row.alight) return notice('Điểm trả phải sau điểm đón.');
   if(config.manual_requests.length>=30) return notice('Tối đa 30 yêu cầu bổ sung.');
   config.manual_requests.push(row);$('detail-dialog').close();start();
 };
 const roleInput=$('passenger-form').elements.role, longTermInput=$('passenger-form').elements.long_term;
 roleInput.onchange=()=>{longTermInput.disabled=roleInput.value!=='LECTURER';if(longTermInput.disabled)longTermInput.checked=false;};
}

async function init() {
 try {
   const meta=await request('/api/config'); defaults=clone(meta.defaults); populate(defaults);
 } catch(err) {notice(err.message);return;}
}

// Event wiring is kept independent of simulation state for import/reset/replay.
document.querySelectorAll('[data-tab]').forEach(b=>b.onclick=()=>switchTab(b.dataset.tab));
fields.forEach(k=>$(k).addEventListener('change',markDirty));
$('run-button').onclick=()=>start();$('compare-button').onclick=()=>start(true);
$('cancel-button').onclick=()=>job&&request('/api/jobs/'+job+'/cancel',{method:'POST'}).catch(err=>notice(err.message));
$('reset-button').onclick=()=>{populate(defaults);markDirty();notice();};
$('export-button').onclick=()=>download(`seatchain-seed-${result?.config.seed??config.seed}.json`,result?{...result,comparison}:{config,comparison});
$('import-button').onclick=()=>$('import-file').click();
$('import-file').onchange=async()=>{try{const f=$('import-file').files[0];if(!f)return;if(f.size>2000000)throw Error('File quá lớn.');const raw=JSON.parse(await f.text()),c=raw.config||raw;const valid=await request('/api/config/validate',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(c)});populate(valid);markDirty();notice();}catch(err){notice('Không đọc được cấu hình: '+err.message);}finally{$('import-file').value='';}};
$('play-button').onclick=play;$('timeline').oninput=()=>{pause();frameIndex=Number($('timeline').value);renderFrame();};
$('speed').onchange=()=>{if(timer){pause();play();}};
for(const id of ['passenger-query','role-filter','status-filter']) $(id).addEventListener('input',()=>{page=1;renderPassengers();});
$('direction-filter').onchange=renderTrips;$('add-passenger').onclick=addPassenger;
$('close-dialog').onclick=()=>$('detail-dialog').close();
$('detail-dialog').addEventListener('click',event=>{if(event.target===$('detail-dialog')){const r=event.target.getBoundingClientRect();if(event.clientX<r.left||event.clientX>r.right||event.clientY<r.top||event.clientY>r.bottom)event.target.close();}});
$('role-filter').innerHTML+=Object.entries(roleNames).map(([k,v])=>`<option value="${k}">${v}</option>`).join('');
init().then(()=>{renderPassengers();renderTrips();renderPriority();renderDecisions();renderIncidents();});
