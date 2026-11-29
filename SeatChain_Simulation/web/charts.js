import {escape as e,time,roleNames} from './format.js';
export function routeMap(frame, data) {
  const counts = (campus) => frame.buses.filter(b=>b.location===campus && b.state==='READY').length;
  let svg = `<svg viewBox="0 0 920 240" role="img" aria-label="Vị trí xe giữa FU HCM và FU Tân Uyên"><defs><pattern id="road" width="17" height="1" patternUnits="userSpaceOnUse"><rect width="9" height="1" fill="#ccd5dd"/></pattern></defs><rect x="190" y="90" width="540" height="66" rx="14" fill="#f5f7fa"/><path d="M190 123H730" stroke="#d3dce4" stroke-dasharray="9 8"/><path d="M255 102h50m-9 -4 9 4-9 4M665 145h-50m9 -4-9 4 9 4" fill="none" stroke="#c6d1db" stroke-width="2"/><circle cx="460" cy="123" r="5" fill="#c8d4df"/><text x="460" y="180" text-anchor="middle" fill="#a3adb6" font-size="16">Điểm giữa</text>`;
  for (const [campus,x,title] of [['HCM',15,'FU HCM'],['TU',730,'FU Tân Uyên']]) {
    svg+=`<rect x="${x}" y="35" width="175" height="175" rx="13" fill="#f8fafc" stroke="#e7edf2"/><rect x="${x+16}" y="51" width="27" height="27" rx="7" fill="#e9eef4"/><path d="M${x+22} 70v-9h15v9m-18 0h21" stroke="#52718d" fill="none"/><text x="${x+53}" y="69" font-size="20" font-weight="600" fill="#24425b">${title}</text><text x="${x+16}" y="101" font-size="16" fill="#8a98a5">${counts(campus)} xe sẵn sàng</text>`;
    const parked = frame.buses.filter(b=>b.location===campus);
    parked.forEach((b,i)=>{const rx=x+16+(i%2)*74,ry=115+Math.floor(i/2)*26;const fill=b.state==='BROKEN'?'#fce8e6':b.state==='DELAYED'?'#fff0db':b.state==='READY'?'#e9eff5':'#eef0f2';const ink=b.state==='BROKEN'?'#ba3b35':b.state==='DELAYED'?'#b7791a':b.state==='READY'?'#26445e':'#8b96a1';const state={READY:'Sẵn sàng',TURNAROUND:'Quay đầu',BROKEN:'Đang sửa',DELAYED:'Trễ khởi hành'}[b.state]||b.state;svg+=`<g><title>${e(b.id)} · ${state}${b.ready?' · '+time(b.ready):''}</title><rect x="${rx}" y="${ry}" width="68" height="22" rx="5" fill="${fill}"/><text x="${rx+34}" y="${ry+15}" text-anchor="middle" font-size="14" fill="${ink}">${e(b.id)}</text></g>`});
    svg+='';
  }
  const moving=frame.buses.filter(b=>['MOVING','REPOSITION'].includes(b.state));
  moving.forEach((b,i)=>{const fraction=b.origin==='HCM'?b.progress:1-b.progress;const x=210+fraction*470,y=b.origin==='HCM'?83+(i%2)*5:130+(i%2)*5;svg+=`<g><title>${e(b.id)} · Đến ${time(b.eta)}</title><rect x="${x-31}" y="${y}" width="63" height="29" rx="7" fill="${b.state==='MOVING'?'#ed8b23':'white'}" stroke="#ed8b23" stroke-width="1.5"/><circle cx="${x-18}" cy="${y+30}" r="3" fill="#30475c"/><circle cx="${x+18}" cy="${y+30}" r="3" fill="#30475c"/><text x="${x}" y="${y+18}" text-anchor="middle" font-size="14" font-weight="600" fill="${b.state==='MOVING'?'white':'#b67321'}">${e(b.id)}</text></g>`});
  return svg+'</svg>';
}
export function groupBars(groups) {
 return groups.map((g,i)=>`<div class="bar-row"><div class="bar-label"><span>${e(g.name)}</span><strong>${g.served}/${g.total} · ${g.rate??0}%</strong></div><div class="track"><div class="fill" style="width:${g.rate??0}%;background:${['#19344a','#507594','#9279bf','#edaa5e'][i]}"></div></div></div>`).join('');
}
export function slotChart(data) {
 const rows=Array.from({length:6},(_,i)=>({total:data.requests.filter(r=>r.slot===i+1).length,served:data.requests.filter(r=>r.slot===i+1 && r.trip_id).length}));
 const max=Math.max(1,...rows.map(r=>r.total));
 let svg='<svg viewBox="0 0 440 155" role="img" aria-label="Yêu cầu và số người được xếp theo slot">';
 rows.forEach((r,i)=>{const x=28+i*68,h=r.total/max*101,served=r.served/max*101;svg+=`<rect x="${x}" y="${118-h}" width="29" height="${h}" rx="4" fill="#edf0f4"/><rect x="${x}" y="${118-served}" width="29" height="${served}" rx="4" fill="#edaa5e"/><text x="${x+14}" y="${108-h}" text-anchor="middle" font-size="14" fill="#6f8190">${r.total}</text><text x="${x+14}" y="140" text-anchor="middle" font-size="14" fill="#8293a0">Slot ${i+1}</text>`});
 return svg+'</svg>';
}

