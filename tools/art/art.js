/* the home's backdrops, one drawing language: a place seen from above at night, light in the middle, people as points of
   light around it. The Haram's own drawing (drawHart) is the first; the stadium, the cinema and the courtyard follow it. */
let sd=1;function R(){sd|=0;sd=sd+0x6D2B79F5|0;let t=Math.imul(sd^sd>>>15,1|sd);t=t+Math.imul(t^t>>>7,61|t)^t;return((t^t>>>14)>>>0)/4294967296}
const G=(c,x0,y0,x1,y1,st)=>{const g=c.createLinearGradient(x0,y0,x1,y1);st.forEach(s=>g.addColorStop(s[0],s[1]));return g};
const RG=(c,x,y,r0,r,st)=>{const g=c.createRadialGradient(x,y,r0,x,y,r);st.forEach(s=>g.addColorStop(s[0],s[1]));return g};
function glow(c,x,y,r,col,a,sy){c.save();c.translate(x,y);c.scale(1,sy||1);c.fillStyle=RG(c,0,0,0,r,[[0,`rgba(${col},${a})`],[.45,`rgba(${col},${a*.32})`],[1,`rgba(${col},0)`]]);c.fillRect(-r,-r,2*r,2*r);c.restore()}
function vignette(c,W,H,a){c.save();c.translate(W*.42,H*.42);c.scale(1,H/W);const g=RG(c,0,0,0,W*.72,[[0,"rgba(0,0,0,0)"],[.5,"rgba(0,0,0,0)"],[1,`rgba(0,0,0,${a})`]]);c.fillStyle=g;c.fillRect(-W,-W,2*W,2*W);c.restore()}

/* ---- the stadium: the bowl turned a little, the crowd in rings, the pitch under the lights ---- */
function stadium(c,W,H){
 const u=W/1920;c.scale(u,u);sd=77;
 const K={x:742,y:318},th=-.3,ct=Math.cos(th),st=Math.sin(th),SQ=.52;
 const P=(x,y,z)=>[K.x+x*ct-y*st,K.y+(x*st+y*ct)*SQ-(z||0)];
 c.fillStyle="#04090a";c.fillRect(0,0,1920,1080);
 c.fillStyle=RG(c,K.x,K.y,100,1500,[[0,"#12302a"],[.4,"#0a1a19"],[1,"#04090a"]]);c.fillRect(0,0,1920,1080);
 const A=486,B=330,sup=(t,k)=>{const cx=Math.cos(t),sy=Math.sin(t),e=.62;return[A*k*Math.sign(cx)*Math.pow(Math.abs(cx),e),B*k*Math.sign(sy)*Math.pow(Math.abs(sy),e)]};
 const ring=(k,z)=>{c.beginPath();for(let i=0;i<=240;i++){const t=i/240*6.28318,q=sup(t,k),p=P(q[0],q[1],z);i?c.lineTo(p[0],p[1]):c.moveTo(p[0],p[1])}c.closePath()};
 // the bowl: three tiers rising outwards
 const Z=k=>(k-1.12)*64;
 for(let k=3.3;k>=1.12;k-=.03){ring(k,Z(k));const t=(k-1.12)/2.2,lit=Math.max(0,1-t*1.15);c.fillStyle=`rgb(${Math.round(8+22*lit)},${Math.round(16+34*lit)},${Math.round(17+34*lit)})`;c.fill()}
 // the crowd
 const fans=(k,t)=>{const a=((t/6.28318)%1+1)%1;if(a>.02&&a<.17)return[[92,170,255],[60,130,236]];if(a>.55&&a<.7)return[[255,212,92],[240,186,60]];return null};
 for(let k=1.2;k<3.1;k+=.034){
  const tier=(k-1.2)%.62;if(tier<.05||tier>.58)continue;                                       // the aisles between the tiers
  const r=(k-1.12)/2,per=2*Math.PI*Math.sqrt((A*A*k*k+B*B*k*k*SQ*SQ)/2),N=Math.floor(per/(6.2+r*2.4)),off=R()*6.28;
  for(let i=0;i<N;i++){const t=off+(i+R()*.7)/N*6.28318;if(R()<.13)continue;if(Math.abs(((t*180/Math.PI)%22.5+22.5)%22.5-11)<.55)continue;   // stairs
   const q=sup(t,k),p=P(q[0],q[1],Z(k));if(p[0]<-10||p[0]>1930||p[1]<-10||p[1]>1090)continue;
   const f=fans(k,t),lit=Math.max(.16,1.02-r*.86),fl=R();let col;
   if(f){const g=f[fl<.5?0:1];col=g.map(v=>v*lit)}else{const v=fl<.5?150:fl<.8?205:96;col=[v*lit*.98,v*lit,v*lit*.96]}
   c.fillStyle=`rgb(${col.map(v=>Math.round(v)).join()})`;const s=2.3+r*1.5;c.beginPath();c.arc(p[0],p[1],s*.5*(1+R()*.35),0,7);c.fill();
   if(fl>.988){c.fillStyle="rgba(255,255,245,.95)";c.beginPath();c.arc(p[0],p[1],s*.75,0,7);c.fill();glow(c,p[0],p[1],14,"255,255,240",.5)}  // a phone's light
  }}
 // the running edge and the boards
 ring(1.16,0);c.fillStyle="#0b1512";c.fill();ring(1.1,0);c.fillStyle="#123226";c.fill();
 const poly=(p,fill)=>{c.beginPath();p.forEach((q,i)=>i?c.lineTo(q[0],q[1]):c.moveTo(q[0],q[1]));c.closePath();c.fillStyle=fill;c.fill()};
 const a=416,b=269;
 poly([P(-a-34,-b-30),P(a+34,-b-30),P(a+34,b+30),P(-a-34,b+30)],"#1d6a41");
 for(let i=0;i<18;i++){const x0=-a+i*2*a/18,x1=x0+2*a/18;poly([P(x0,-b),P(x1,-b),P(x1,b),P(x0,b)],i%2?"#2f9a5c":"#268650")}
 // boards around the pitch
 const bd=(x0,y0,x1,y1,col)=>{const h=11;poly([P(x0,y0,0),P(x1,y1,0),P(x1,y1,h),P(x0,y0,h)],col)};
 for(let i=0;i<22;i++){const x0=-a-26+i*(2*a+52)/22,x1=x0+(2*a+52)/22-2;bd(x0,-b-24,x1,-b-24,i%3===0?"#2fd4c0":i%3===1?"#f3f7f4":"#0f3d8f")}
 for(let i=0;i<14;i++){const y0=-b-24+i*(2*b+48)/14,y1=y0+(2*b+48)/14-2;bd(-a-30,y0,-a-30,y1,i%2?"#f3f7f4":"#2fd4c0")}
 // lines
 c.strokeStyle="rgba(255,255,255,.93)";c.lineWidth=2.6;c.lineJoin="round";
 const L=p=>{c.beginPath();p.forEach((q,i)=>{const w=P(q[0],q[1]);i?c.lineTo(w[0],w[1]):c.moveTo(w[0],w[1])});c.stroke()};
 const m=2*a/105,circ=(x,y,r,t0,t1)=>{const o=[];for(let i=0;i<=60;i++){const t=t0+(t1-t0)*i/60;o.push([x+r*Math.cos(t),y+r*Math.sin(t)])}L(o)};
 L([[-a,-b],[a,-b],[a,b],[-a,b],[-a,-b]]);L([[0,-b],[0,b]]);circ(0,0,9.15*m,0,6.2832);
 [-1,1].forEach(s=>{const e=s*a;L([[e,-20.15*m],[e-s*16.5*m,-20.15*m],[e-s*16.5*m,20.15*m],[e,20.15*m]]);L([[e,-9.16*m],[e-s*5.5*m,-9.16*m],[e-s*5.5*m,9.16*m],[e,9.16*m]]);
  const an=Math.acos(5.5/9.15);circ(e-s*11*m,0,9.15*m,s>0?Math.PI-an:-an,s>0?Math.PI+an:an);
  c.fillStyle="#fff";const q=P(e-s*11*m,0);c.beginPath();c.arc(q[0],q[1],2.6,0,7);c.fill();
  // the goal
  c.lineWidth=2.2;const g0=P(e,-3.66*m),g1=P(e,3.66*m),h=22;c.beginPath();c.moveTo(g0[0],g0[1]);c.lineTo(g0[0],g0[1]-h);c.lineTo(g1[0],g1[1]-h);c.lineTo(g1[0],g1[1]);c.stroke();
  c.fillStyle="rgba(255,255,255,.16)";c.beginPath();c.moveTo(g0[0],g0[1]);c.lineTo(g0[0],g0[1]-h);c.lineTo(g1[0],g1[1]-h);c.lineTo(g1[0],g1[1]);c.closePath();c.fill();c.lineWidth=2.6});
 c.fillStyle="#fff";{const q=P(0,0);c.beginPath();c.arc(q[0],q[1],3.2,0,7);c.fill()}
 // the light on the grass, and the players with their four shadows
 glow(c,K.x-40,K.y-20,430,"235,255,232",.34,SQ);
 const pl=[[-300,10,0],[-210,-120,0],[-222,-40,0],[-226,60,0],[-196,140,0],[-90,-70,0],[-100,40,0],[-70,120,0],[40,-120,0],[66,10,0],[52,104,0],[318,-8,1],[232,-130,1],[242,-44,1],[236,52,1],[214,136,1],[120,-84,1],[112,28,1],[126,96,1],[-20,-150,1],[-46,-14,1],[-10,72,1]];
 pl.forEach(q=>{const p=P(q[0],q[1]);[[9,3],[-9,3],[8,-3],[-8,-3]].forEach(d=>{c.strokeStyle="rgba(3,30,16,.35)";c.lineWidth=3;c.lineCap="round";c.beginPath();c.moveTo(p[0],p[1]);c.lineTo(p[0]+d[0],p[1]+d[1]);c.stroke()});
  c.strokeStyle=q[2]?"#ffd75a":"#2f7ff0";c.lineWidth=5.4;c.beginPath();c.moveTo(p[0],p[1]-3);c.lineTo(p[0],p[1]-11);c.stroke();c.fillStyle="#f0cfae";c.beginPath();c.arc(p[0],p[1]-15.5,2.7,0,7);c.fill()});
 {const p=P(8,-8);c.fillStyle="#fff";c.beginPath();c.arc(p[0],p[1]-2,3,0,7);c.fill()}
 // the roof's lights: four banks and their beams through the haze
 c.save();c.globalCompositeOperation="lighter";
 [[-2.5,2.86],[2.35,3.02],[.55,2.9],[-.62,2.86]].forEach(([t,k])=>{const q=sup(t,k),p=P(q[0],q[1],Z(k)+110),o=P(q[0]*.16,q[1]*.16);
  const dx=o[0]-p[0],dy=o[1]-p[1],d=Math.hypot(dx,dy),nx=-dy/d,ny=dx/d,g=c.createLinearGradient(p[0],p[1],o[0],o[1]);g.addColorStop(0,"rgba(214,255,240,.34)");g.addColorStop(.5,"rgba(190,250,230,.08)");g.addColorStop(1,"rgba(190,250,230,0)");
  c.fillStyle=g;c.beginPath();c.moveTo(p[0]+nx*20,p[1]+ny*20);c.lineTo(p[0]-nx*20,p[1]-ny*20);c.lineTo(o[0]-nx*330,o[1]-ny*330);c.lineTo(o[0]+nx*330,o[1]+ny*330);c.closePath();c.fill();
  glow(c,p[0],p[1],210,"224,255,244",.6);for(let i=-3;i<=3;i++){c.fillStyle="#fff";c.beginPath();c.arc(p[0]+nx*i*9,p[1]+ny*i*9,4.6,0,7);c.fill()}});
 c.restore();
 c.setTransform(1,0,0,1,0,0);vignette(c,W,H,.78);
}

/* ---- the cinema: rows of seats around a lit screen, its colours falling on them ---- */
function cinema(c,W,H,pal){
 const u=W/1920;c.scale(u,u);sd=515;pal=pal||{sky:[[0,"#123a63"],[.42,"#5c7fa6"],[.66,"#f0b98a"],[1,"#ffdfae"]],li:[255,214,160],amb:[70,120,170]};
 c.fillStyle="#04080a";c.fillRect(0,0,1920,1080);
 const S={x:760,y:236},k=.5;
 c.fillStyle=RG(c,S.x,S.y+60,40,1350,[[0,`rgb(${pal.amb.map(v=>v*.36|0)})`],[.3,`rgb(${pal.amb.map(v=>v*.17|0)})`],[1,"#04080a"]]);c.fillRect(0,0,1920,1080);
 // side walls: slim vertical lamps
 for(let i=0;i<9;i++){[-1,1].forEach(s=>{const x=S.x+s*(420+i*92),y0=60+i*9,h=210+i*26,a=.5-i*.045;c.fillStyle=G(c,0,y0,0,y0+h,[[0,`rgba(255,190,120,0)`],[.5,`rgba(255,196,128,${a*.55})`],[1,`rgba(255,190,120,0)`]]);c.fillRect(x-2,y0,4,h);glow(c,x,y0+h/2,60,"255,180,110",a*.2,2)})}
 // the screen, a little curved
 const w=330,h=164,cv=16,scr=()=>{c.beginPath();c.moveTo(S.x-w,S.y-h);c.quadraticCurveTo(S.x,S.y-h+cv,S.x+w,S.y-h);c.lineTo(S.x+w,S.y+h*.86);c.quadraticCurveTo(S.x,S.y+h*.86+cv*1.5,S.x-w,S.y+h*.86);c.closePath()};
 glow(c,S.x,S.y,760,pal.li.join(),.34,.62);
 c.save();scr();c.clip();c.fillStyle=G(c,0,S.y-h,0,S.y+h,pal.sky);c.fillRect(S.x-w,S.y-h,2*w,2*h+40);
 glow(c,S.x+92,S.y+34,170,"255,240,205",.9);c.fillStyle="#fff4d8";c.beginPath();c.arc(S.x+92,S.y+34,25,0,7);c.fill();
 [[.42,"#a9745f",38,140],[.6,"#6b4b52",30,96],[.78,"#2c2a3a",24,70]].forEach(([yy,col,am,l],i)=>{c.fillStyle=col;c.beginPath();c.moveTo(S.x-w,S.y+h+40);for(let x=-w;x<=w;x+=6)c.lineTo(S.x+x,S.y-h+2*h*yy+Math.sin(x/l+i*2.1)*am*.6+Math.sin(x/(l*.37)+i)*am*.24);c.lineTo(S.x+w,S.y+h+40);c.closePath();c.fill()});
 // one rider crossing the dunes
 c.restore();
 c.strokeStyle="rgba(255,255,255,.22)";c.lineWidth=2;scr();c.stroke();
 // the floor in front of the screen
 c.save();c.translate(S.x,S.y+h+10);c.scale(1,.26);c.fillStyle=RG(c,0,0,0,560,[[0,`rgba(${pal.li},.5)`],[1,`rgba(${pal.li},0)`]]);c.fillRect(-700,-100,1400,760);c.restore();
 // the rows
 const O={x:S.x,y:S.y+h-30};
 for(let r=250,i=0;r<1500;r+=46+i*1.5,i++){
  const ry=r*k,N=Math.floor(Math.PI*r*.9/(27+i*.9)),z=1+i*.045;
  for(let j=0;j<=N;j++){const t=Math.PI*(.04+.92*j/N);if(Math.abs(t-Math.PI*.335)<.018+4/r||Math.abs(t-Math.PI*.665)<.018+4/r)continue;                                  // the aisles
   const x=O.x+r*Math.cos(t),y=O.y+ry*Math.sin(t);if(x<-40||x>1960||y>1120)continue;
   const d=Math.hypot(x-S.x,(y-S.y)*1.5),li=Math.max(0,1.15-d/1050),e=li*li,base=[20,25,30],sit=R()<.55;
   const mix=(q,v)=>q.map((b,n)=>Math.round(b+(v[n]-b)*e));
   // the seat back, lit along its top edge from the screen
   const sw=9.4*z,sh=15*z;c.fillStyle=`rgb(${mix([15,20,23],[112,60,48])})`;c.beginPath();c.moveTo(x-sw,y+sh*.6);c.lineTo(x-sw,y-sh*.35);c.quadraticCurveTo(x-sw,y-sh*.75,x-sw*.55,y-sh*.75);c.lineTo(x+sw*.55,y-sh*.75);c.quadraticCurveTo(x+sw,y-sh*.75,x+sw,y-sh*.35);c.lineTo(x+sw,y+sh*.6);c.closePath();c.fill();
   c.strokeStyle=`rgba(${pal.li},${(.1+.72*e).toFixed(3)})`;c.lineWidth=1.7;c.beginPath();c.moveTo(x-sw*.8,y-sh*.66);c.quadraticCurveTo(x,y-sh*.86,x+sw*.8,y-sh*.66);c.stroke();
   if(sit){const hy=y-sh*1.02,hr=5.6*z;c.fillStyle=`rgb(${mix([12,15,18],[64,44,40])})`;c.beginPath();c.arc(x,hy,hr,0,7);c.fill();c.strokeStyle=`rgba(${pal.li},${(.12+.8*e).toFixed(3)})`;c.lineWidth=1.6;c.beginPath();c.arc(x,hy,hr,-2.6,-.5);c.stroke()}
  }}
 c.setTransform(1,0,0,1,0,0);vignette(c,W,H,.8);
}

/* ---- the courtyard: arches lit from inside, their light on the polished floor, a crescent above ---- */
function court(c,W,H){
 const u=W/1920;c.scale(u,u);sd=99;
 c.fillStyle=G(c,0,0,0,620,[[0,"#030a12"],[.5,"#07232c"],[1,"#0f4646"]]);c.fillRect(0,0,1920,1080);
 for(let i=0;i<420;i++){const x=R()*1920,y=R()*330,a=(.25+R()*.75)*(1-y/420);c.fillStyle=`rgba(236,250,255,${a.toFixed(3)})`;c.beginPath();c.arc(x,y,.5+R()*1.1,0,7);c.fill()}
 // the crescent
 {const x=664,y=112,r=42;glow(c,x,y,230,"255,236,190",.32);c.save();c.beginPath();c.rect(0,0,1920,1080);c.arc(x+18,y-12,r*.86,0,7);c.clip("evenodd");c.fillStyle="#fff2cf";c.beginPath();c.arc(x,y,r,0,7);c.fill();c.restore()}
 const hz=560,top=300;
 // the dome and two minarets behind the arcade
 const sil=G(c,0,90,0,hz,[[0,"#123b40"],[1,"#0a2529"]]);c.fillStyle=sil;
 const dome=(x,y,r)=>{c.beginPath();c.moveTo(x-r,y);c.bezierCurveTo(x-r*1.08,y-r*.72,x-r*.42,y-r*.98,x,y-r*1.34);c.bezierCurveTo(x+r*.42,y-r*.98,x+r*1.08,y-r*.72,x+r,y);c.closePath();c.fill();c.fillRect(x-2,y-r*1.34-34,4,36);c.beginPath();c.arc(x,y-r*1.34-38,6,0,7);c.fill()};
 dome(806,top+6,112);c.fillRect(684,top-6,244,60);
 [[1040,34],[556,34]].forEach(([x,w])=>{c.fillStyle=sil;c.fillRect(x-w/2,96,w,460);c.fillRect(x-w*.85,196,w*1.7,14);c.fillRect(x-w*.75,140,w*1.5,10);c.beginPath();c.moveTo(x-w*.5,96);c.quadraticCurveTo(x-w*.42,62,x,34);c.quadraticCurveTo(x+w*.42,62,x+w*.5,96);c.closePath();c.fill();
  c.fillStyle="rgba(255,206,128,.9)";[[0,160],[0,222]].forEach(q=>{c.beginPath();c.arc(x+q[0],q[1]-6,5,Math.PI,0);c.rect(x+q[0]-5,q[1]-6,10,14);c.fill()});glow(c,x,190,120,"255,196,110",.2)});
 // the arcade
 const wall=G(c,0,top,0,hz,[[0,"#154348"],[.3,"#113539"],[1,"#0b2428"]]);c.fillStyle=wall;c.fillRect(0,top+36,1920,hz-top-36);
 c.fillStyle="#1d5a5e";c.fillRect(0,top+30,1920,8);c.fillStyle="rgba(255,214,150,.28)";c.fillRect(0,top+38,1920,2);
 for(let x=-6;x<1926;x+=16){c.fillStyle="#154348";c.beginPath();c.moveTo(x,top+30);c.lineTo(x,top+20);c.lineTo(x+4,top+14);c.lineTo(x+8,top+20);c.lineTo(x+8,top+30);c.closePath();c.fill()}
 const aw=148,gap=36,arch=(x,y,w,h)=>{c.beginPath();c.moveTo(x-w/2,y);c.lineTo(x-w/2,y-h*.52);c.bezierCurveTo(x-w*.53,y-h*.8,x-w*.2,y-h*.9,x,y-h);c.bezierCurveTo(x+w*.2,y-h*.9,x+w*.53,y-h*.8,x+w/2,y-h*.52);c.lineTo(x+w/2,y);c.closePath()};
 for(let i=-1;i<12;i++){const x=76+i*(aw+gap)-24;
  arch(x,hz,aw+16,206);c.fillStyle="#1c5458";c.fill();arch(x,hz,aw,196);c.fillStyle=G(c,0,hz-196,0,hz,[[0,"#6b3f14"],[.4,"#d48a35"],[.75,"#ffd089"],[1,"#ffe6b8"]]);c.fill();
  c.save();arch(x,hz,aw,196);c.clip();arch(x+12,hz,aw*.62,150);c.fillStyle="rgba(92,46,10,.5)";c.fill();arch(x+16,hz,aw*.4,120);c.fillStyle="rgba(255,226,170,.75)";c.fill();
  // a hanging lamp
  c.strokeStyle="rgba(60,30,8,.8)";c.lineWidth=2;c.beginPath();c.moveTo(x,hz-196);c.lineTo(x,hz-128);c.stroke();glow(c,x,hz-118,60,"255,248,220",.9);c.fillStyle="#fffbe9";c.beginPath();c.arc(x,hz-118,8,0,7);c.fill();c.restore();
  arch(x,hz,aw,196);c.strokeStyle="rgba(255,220,160,.5)";c.lineWidth=2;c.stroke();
  glow(c,x,hz-60,170,"255,190,104",.16)}
 // the floor: marble, with the arches' light on it
 c.fillStyle=G(c,0,hz,0,1080,[[0,"#1b4a4c"],[.25,"#0e2b2f"],[1,"#050d10"]]);c.fillRect(0,hz,1920,520);
 for(let i=-1;i<12;i++){const x=76+i*(aw+gap)-24,vx=880,f=(x-vx);const x0=x-aw*.46,x1=x+aw*.46,b0=vx+(x0-vx)*1.62,b1=vx+(x1-vx)*1.62;c.fillStyle=G(c,0,hz,0,hz+330,[[0,"rgba(255,206,130,.62)"],[.4,"rgba(255,190,110,.2)"],[1,"rgba(255,190,110,0)"]]);c.beginPath();c.moveTo(x0,hz);c.lineTo(x1,hz);c.lineTo(b1,hz+330);c.lineTo(b0,hz+330);c.closePath();c.fill()}
 c.strokeStyle="rgba(4,20,22,.42)";c.lineWidth=2;for(let i=-26;i<=26;i++){c.beginPath();c.moveTo(880+i*60,hz);c.lineTo(880+i*240,1080);c.stroke()}
 for(let i=1,y=hz;i<14;i++){y+=6+i*i*.62;c.beginPath();c.moveTo(0,y);c.lineTo(1920,y);c.stroke()}
 // worshippers in the courtyard, small and calm
 for(let i=0;i<46;i++){const y=hz+24+R()*R()*210,x=120+R()*1680,s=.55+(y-hz)/230;c.fillStyle=R()<.62?"rgba(240,244,238,.94)":"rgba(16,28,32,.95)";c.beginPath();c.moveTo(x-5*s,y);c.quadraticCurveTo(x-6*s,y-20*s,x,y-23*s);c.quadraticCurveTo(x+6*s,y-20*s,x+5*s,y);c.closePath();c.fill();c.fillStyle="rgba(226,190,150,.95)";c.beginPath();c.arc(x,y-26*s,3.4*s,0,7);c.fill();
  c.save();c.globalAlpha=.28;c.fillStyle="#02080a";c.beginPath();c.ellipse(x,y+1,9*s,2.4*s,0,0,7);c.fill();c.restore()}
 c.setTransform(1,0,0,1,0,0);vignette(c,W,H,.62);
}

/* ---- the children's sky: balloons over the hills at sunrise ---- */
function balloons(c,W,H){
 const u=W/1920;c.scale(u,u);sd=31;
 c.fillStyle=G(c,0,0,0,760,[[0,"#0e4a86"],[.45,"#2f8fd0"],[.75,"#9ad4e6"],[1,"#ffe6b0"]]);c.fillRect(0,0,1920,1080);
 glow(c,980,560,620,"255,232,170",.8);c.fillStyle="#fff6d6";c.beginPath();c.arc(980,548,62,0,7);c.fill();
 const cloud=(x,y,s,a)=>{c.fillStyle=`rgba(255,255,255,${a})`;c.beginPath();[[0,0,40],[46,-18,52],[104,-6,44],[150,6,30],[-40,10,28]].forEach(q=>{c.moveTo(x+(q[0]+q[2])*s,y+q[1]*s);c.arc(x+q[0]*s,y+q[1]*s,q[2]*s,0,7)});c.rect(x-58*s,y+2*s,226*s,30*s);c.fill()};
 cloud(180,300,1,.32);cloud(1250,190,1.15,.4);cloud(520,470,.8,.35);cloud(1610,380,1,.32);
 [[610,"#6cb79a",46,240],[690,"#3f9a80",40,180],[770,"#1f7468",34,150],[860,"#0f4d4b",28,130]].forEach(([y,col,am,l],i)=>{c.fillStyle=col;c.beginPath();c.moveTo(0,1080);for(let x=0;x<=1920;x+=8)c.lineTo(x,y+Math.sin(x/l+i*1.9)*am+Math.sin(x/(l*.43)+i)*am*.3);c.lineTo(1920,1080);c.closePath();c.fill()});
 const bal=(x,y,r,cols)=>{c.save();c.translate(x,y);
  const shape=()=>{c.beginPath();c.moveTo(-r*.24,r*1.34);c.bezierCurveTo(-r*.5,r*.96,-r,r*.6,-r,0);c.bezierCurveTo(-r,-r*1.34,r,-r*1.34,r,0);c.bezierCurveTo(r,r*.6,r*.5,r*.96,r*.24,r*1.34);c.closePath()};
  c.save();shape();c.fillStyle=cols[0];c.fill();c.clip();const n=9;for(let i=0;i<n;i++){const a0=-Math.PI/2+i*Math.PI/n,a1=a0+Math.PI/n,x0=Math.sin(a0)*r*1.02,x1=Math.sin(a1)*r*1.02;c.fillStyle=cols[i%cols.length];c.beginPath();c.moveTo(x0*.05,-r*1.05);c.bezierCurveTo(x0*1.05,-r*.7,x0*1.1,r*.35,x0*.26,r*1.36);c.lineTo(x1*.26,r*1.36);c.bezierCurveTo(x1*1.1,r*.35,x1*1.05,-r*.7,x1*.05,-r*1.05);c.closePath();c.fill()}
  c.fillStyle=RG(c,-r*.36,-r*.4,0,r*1.7,[[0,"rgba(255,255,255,.42)"],[.4,"rgba(255,255,255,0)"],[1,"rgba(6,24,50,.5)"]]);c.fillRect(-r*1.1,-r*1.2,r*2.2,r*2.7);c.restore();
  c.strokeStyle="rgba(60,40,24,.75)";c.lineWidth=Math.max(1.4,r*.016);[-.2,-.07,.07,.2].forEach(k=>{c.beginPath();c.moveTo(r*k*1.1,r*1.34);c.lineTo(r*k*.8,r*1.62);c.stroke()});
  c.fillStyle="#8a5a2f";c.beginPath();c.moveTo(-r*.19,r*1.62);c.lineTo(r*.19,r*1.62);c.lineTo(r*.15,r*1.9);c.lineTo(-r*.15,r*1.9);c.closePath();c.fill();c.fillStyle="rgba(255,226,170,.35)";c.fillRect(-r*.2,r*1.62,r*.4,r*.05);c.restore()};
 bal(770,226,128,["#ff6b5a","#ffd166","#ffffff"]);bal(560,392,56,["#2fd4c0","#ffffff"]);bal(1010,372,46,["#ffb347","#ff7a59"]);bal(1180,250,30,["#ffffff","#3f8fe0"]);
 c.setTransform(1,0,0,1,0,0);vignette(c,W,H,.5);
}

/* ---- the wall of channels: screens in a curve, each with its own picture, their light on the floor ---- */
function wall(c,W,H){
 const u=W/1920;c.scale(u,u);sd=2027;
 c.fillStyle="#04080b";c.fillRect(0,0,1920,1080);c.fillStyle=RG(c,742,270,60,1300,[[0,"#143243"],[.45,"#0a1a22"],[1,"#04080b"]]);c.fillRect(0,0,1920,1080);
 const pic={
  sea:(g,w,h)=>{g.fillStyle=G(g,0,0,0,h,[[0,"#0b4a86"],[.5,"#69b7dd"],[.52,"#0f5f8c"],[1,"#083a5c"]]);g.fillRect(0,0,w,h);g.fillStyle="#fff";g.beginPath();g.moveTo(w*.42,h*.58);g.lineTo(w*.52,h*.2);g.lineTo(w*.62,h*.58);g.closePath();g.fill();g.fillStyle="#eac07a";g.fillRect(w*.38,h*.6,w*.3,h*.05)},
  dune:(g,w,h)=>{g.fillStyle=G(g,0,0,0,h,[[0,"#23407a"],[.6,"#f2a874"],[1,"#ffd9a0"]]);g.fillRect(0,0,w,h);g.fillStyle="#fff1cc";g.beginPath();g.arc(w*.7,h*.42,h*.1,0,7);g.fill();[["#b4643e",.62],["#6e3828",.78]].forEach(([k,y],i)=>{g.fillStyle=k;g.beginPath();g.moveTo(0,h);for(let x=0;x<=w;x+=4)g.lineTo(x,h*y+Math.sin(x/(w*.16)+i*2)*h*.06);g.lineTo(w,h);g.closePath();g.fill()})},
  news:(g,w,h)=>{g.fillStyle=G(g,0,0,w,h,[[0,"#0c2f7a"],[1,"#1470b8"]]);g.fillRect(0,0,w,h);g.strokeStyle="rgba(255,255,255,.25)";g.lineWidth=1.5;for(let i=0;i<5;i++){g.beginPath();g.ellipse(w*.66,h*.44,h*.34*(1-i*.24),h*.34,0,0,7);g.stroke()}g.fillStyle="#10203a";g.beginPath();g.arc(w*.34,h*.42,h*.13,0,7);g.fill();g.beginPath();g.ellipse(w*.34,h*.82,h*.26,h*.28,0,0,7);g.fill();g.fillStyle="#e23b4a";g.fillRect(0,h*.8,w,h*.13);g.fillStyle="#fff";g.fillRect(w*.08,h*.845,w*.6,h*.035)},
  pitch:(g,w,h)=>{for(let i=0;i<8;i++){g.fillStyle=i%2?"#2f9a5c":"#268650";g.fillRect(i*w/8,0,w/8+1,h)}g.strokeStyle="rgba(255,255,255,.9)";g.lineWidth=1.8;g.strokeRect(w*.06,h*.1,w*.88,h*.8);g.beginPath();g.moveTo(w/2,h*.1);g.lineTo(w/2,h*.9);g.stroke();g.beginPath();g.arc(w/2,h/2,h*.17,0,7);g.stroke();[[.3,.4,0],[.38,.66,0],[.24,.6,0],[.62,.36,1],[.72,.58,1],[.58,.7,1]].forEach(q=>{g.fillStyle=q[2]?"#ffd75a":"#2f7ff0";g.beginPath();g.arc(w*q[0],h*q[1],3,0,7);g.fill()})},
  city:(g,w,h)=>{g.fillStyle=G(g,0,0,0,h,[[0,"#0a1836"],[1,"#2c4a86"]]);g.fillRect(0,0,w,h);for(let x=0;x<w;){const b=w*(.05+R()*.08),t=h*(.3+R()*.45);g.fillStyle="#0a1226";g.fillRect(x,h-t,b,t);g.fillStyle="rgba(255,214,130,.9)";for(let y=h-t+4;y<h-4;y+=6)for(let k=x+2;k<x+b-3;k+=5)if(R()<.42)g.fillRect(k,y,2,2.6);x+=b+1}},
  toon:(g,w,h)=>{g.fillStyle=G(g,0,0,0,h,[[0,"#2f9be0"],[1,"#aee6f0"]]);g.fillRect(0,0,w,h);g.fillStyle="#5cc27a";g.beginPath();g.ellipse(w*.3,h*1.02,w*.5,h*.34,0,0,7);g.fill();g.fillStyle="#3aa668";g.beginPath();g.ellipse(w*.8,h*1.05,w*.4,h*.4,0,0,7);g.fill();g.fillStyle="#ffd166";g.beginPath();g.arc(w*.76,h*.28,h*.13,0,7);g.fill();g.fillStyle="#ff6b5a";g.beginPath();g.arc(w*.36,h*.42,h*.15,0,7);g.fill()},
  deep:(g,w,h)=>{g.fillStyle=G(g,0,0,0,h,[[0,"#0b6f86"],[1,"#04293f"]]);g.fillRect(0,0,w,h);for(let i=0;i<9;i++){const x=w*R(),y=h*(.15+R()*.7),s=h*(.05+R()*.05);g.fillStyle=["#ffb347","#ffe08a","#7fe3d4"][i%3];g.beginPath();g.ellipse(x,y,s*1.5,s*.8,0,0,7);g.fill();g.beginPath();g.moveTo(x+s*1.2,y);g.lineTo(x+s*2.2,y-s*.8);g.lineTo(x+s*2.2,y+s*.8);g.closePath();g.fill()}},
  mosque:(g,w,h)=>{g.fillStyle=G(g,0,0,0,h,[[0,"#052a33"],[1,"#138076"]]);g.fillRect(0,0,w,h);g.fillStyle="#fff2cf";g.beginPath();g.arc(w*.74,h*.26,h*.1,0,7);g.fill();g.fillStyle="#052a33";g.beginPath();g.arc(w*.77,h*.23,h*.09,0,7);g.fill();g.beginPath();g.moveTo(w*.2,h);g.lineTo(w*.2,h*.66);g.quadraticCurveTo(w*.22,h*.4,w*.42,h*.28);g.quadraticCurveTo(w*.62,h*.4,w*.64,h*.66);g.lineTo(w*.64,h);g.closePath();g.fill();g.fillRect(w*.8,h*.36,w*.05,h*.7)},
  peak:(g,w,h)=>{g.fillStyle=G(g,0,0,0,h,[[0,"#3b6fa6"],[1,"#d9e8ee"]]);g.fillRect(0,0,w,h);g.fillStyle="#46617a";g.beginPath();g.moveTo(-5,h);g.lineTo(w*.34,h*.26);g.lineTo(w*.7,h);g.closePath();g.fill();g.fillStyle="#fff";g.beginPath();g.moveTo(w*.22,h*.5);g.lineTo(w*.34,h*.26);g.lineTo(w*.46,h*.5);g.lineTo(w*.38,h*.46);g.lineTo(w*.32,h*.54);g.closePath();g.fill();g.fillStyle="#2c4256";g.beginPath();g.moveTo(w*.4,h);g.lineTo(w*.74,h*.44);g.lineTo(w*1.1,h);g.closePath();g.fill()},
  food:(g,w,h)=>{g.fillStyle=RG(g,w*.5,h*.5,4,w*.6,[[0,"#7a3f1c"],[1,"#2a130a"]]);g.fillRect(0,0,w,h);g.fillStyle="#f3efe6";g.beginPath();g.arc(w*.5,h*.54,h*.36,0,7);g.fill();g.fillStyle="#e9a23b";g.beginPath();g.arc(w*.5,h*.54,h*.25,0,7);g.fill();g.fillStyle="#b9472f";[[.44,.48],[.56,.5],[.5,.62]].forEach(q=>{g.beginPath();g.arc(w*q[0],h*q[1],h*.07,0,7);g.fill()});g.fillStyle="#4f9a4a";g.beginPath();g.arc(w*.5,h*.5,h*.04,0,7);g.fill()}};
 const seq=["dune","pitch","sea","mosque","news","toon","city","deep","peak","food"],X0=742,Y0=118,hh=106,gp=12,cols=7,rows=4,pt=(cx,cy)=>{const a=(cx)*.212,x=X0+Math.sin(a)*900,d=1/(1.02-.32*(1-Math.cos(a))*2.2);return[x,Y0+130+(cy-130)*d*1.0,d]};
 const quad=(x0,x1,y0,y1)=>{const a=pt(x0,y0),b=pt(x1,y0),q=pt(x1,y1),d=pt(x0,y1);return[a,b,q,d]};
 const all=[];for(let r=0;r<rows;r++)for(let i=0;i<cols;i++){const x=i-(cols-1)/2;all.push([r,i,quad(x-.47,x+.47,r*(hh+gp)-90,r*(hh+gp)-90+hh)])}
 const tex=[];const mk=(nm)=>{const v=document.createElement("canvas");v.width=360;v.height=212;pic[nm](v.getContext("2d"),360,212);return v};
 all.forEach(([r,i,q],n)=>{const im=mk(seq[(i*3+r*2+(i>>1)*r)%seq.length]),x0=Math.min(q[0][0],q[3][0]),x1=Math.max(q[1][0],q[2][0]),w=x1-x0;tex.push(im);
  const far=Math.min(1,Math.abs(i-(cols-1)/2)/((cols-1)/2)),k=1-.3*far;
  for(let s=0;s<w;s+=1){const t=(s+.5)/w,yt=q[0][1]+(q[1][1]-q[0][1])*t,yb=q[3][1]+(q[2][1]-q[3][1])*t;c.drawImage(im,Math.min(359,t*360),0,1,212,x0+s,yt,1.6,yb-yt)}
  c.beginPath();q.forEach((p,j)=>j?c.lineTo(p[0],p[1]):c.moveTo(p[0],p[1]));c.closePath();c.fillStyle=`rgba(4,9,13,${(1-k).toFixed(3)})`;c.fill();c.strokeStyle="rgba(210,240,250,.26)";c.lineWidth=1.6;c.stroke();
  const gl=c.createLinearGradient(q[0][0],q[0][1],q[2][0],q[2][1]);gl.addColorStop(0,"rgba(255,255,255,.16)");gl.addColorStop(.35,"rgba(255,255,255,0)");c.fillStyle=gl;c.fill()});
 // the floor: the wall again, upside down and fading
 const fy=Y0+130+(3*(hh+gp)-90+hh-130)*.98+26;
 c.save();c.beginPath();c.rect(0,fy,1920,1080-fy);c.clip();const tmp=document.createElement("canvas");tmp.width=W;tmp.height=H;tmp.getContext("2d").drawImage(c.canvas,0,0);c.fillStyle="#050b0f";c.fillRect(0,fy,1920,1080);
 c.save();c.translate(0,2*fy);c.scale(1,-1);c.globalAlpha=.42;c.drawImage(tmp,0,0,1920,1080);c.restore();
 c.fillStyle=G(c,0,fy,0,fy+430,[[0,"rgba(5,11,15,.15)"],[.55,"rgba(5,11,15,.82)"],[1,"rgba(5,11,15,1)"]]);c.fillRect(0,fy,1920,1080);c.fillStyle="rgba(190,230,240,.22)";c.fillRect(0,fy,1920,1.5);c.restore();
 glow(c,742,300,620,"150,220,240",.1,.6);
 c.setTransform(1,0,0,1,0,0);vignette(c,W,H,.74);
}

/* ---- a halo of points, for the assistant and the settings: seeds of a sunflower, each a small light ---- */
function halo(c,W,H,pal){
 const u=W/1920;c.scale(u,u);sd=8;c.fillStyle="#050b0d";c.fillRect(0,0,1920,1080);
 const K={x:742,y:330};c.fillStyle=RG(c,K.x,K.y,20,1200,[[0,`rgba(${pal[0]},.5)`],[.35,`rgba(${pal[0]},.16)`],[1,`rgba(${pal[0]},0)`]]);c.fillRect(0,0,1920,1080);
 const n=2600,ga=Math.PI*(3-Math.sqrt(5));
 for(let i=1;i<n;i++){const r=13.4*Math.sqrt(i),a=i*ga,x=K.x+r*Math.cos(a),y=K.y+r*Math.sin(a)*.92;if(x<-10||x>1930||y<-10||y>1090)continue;
  const t=r/690,w=.5+.5*Math.sin(a*8+r*.018),s=(1.6+4.8*Math.exp(-t*1.9)*(.55+.6*w)),al=Math.max(.05,(1-t*.9)*(.35+.65*w)),mixv=Math.min(1,t*1.4),col=pal[1].map((v,j)=>Math.round(v+(pal[2][j]-v)*mixv));
  c.fillStyle=`rgba(${col},${al.toFixed(3)})`;c.beginPath();c.arc(x,y,s,0,7);c.fill()}
 glow(c,K.x,K.y,330,pal[1].join(),.5);
 // the assistant's own mark at its heart: a speech bubble with three points
 if(pal[3]){c.save();c.translate(K.x,K.y-4);c.shadowColor=`rgba(${pal[1]},.85)`;c.shadowBlur=70*u;c.fillStyle="#fff";c.beginPath();
  c.moveTo(-84,-72);c.lineTo(84,-72);c.quadraticCurveTo(116,-72,116,-40);c.lineTo(116,30);c.quadraticCurveTo(116,62,84,62);c.lineTo(-10,62);c.lineTo(-62,102);c.lineTo(-62,62);c.lineTo(-84,62);c.quadraticCurveTo(-116,62,-116,30);c.lineTo(-116,-40);c.quadraticCurveTo(-116,-72,-84,-72);c.closePath();c.fill();
  c.shadowBlur=0;c.fillStyle="#0f6f66";[-50,0,50].forEach(x=>{c.beginPath();c.arc(x,-5,13,0,7);c.fill()});c.restore()}
 c.setTransform(1,0,0,1,0,0);vignette(c,W,H,.7);
}
/* ---- a thing drawn with points of light: the shape filled with small lamps, brighter towards the top ---- */
function lamps(c,W,H,d,box,pal,extra){
 const u=W/1920;c.scale(u,u);sd=64;c.fillStyle="#050b0c";c.fillRect(0,0,1920,1080);
 const K={x:742,y:322},P=new Path2D(d),[bw,bh,k]=box,ox=K.x-bw*k/2,oy=K.y-bh*k/2;
 c.fillStyle=RG(c,K.x,K.y,20,1100,[[0,`rgba(${pal[0]},.42)`],[.4,`rgba(${pal[0]},.12)`],[1,`rgba(${pal[0]},0)`]]);c.fillRect(0,0,1920,1080);
 // a floor of faint lamps around it
 for(let y=-6;y<1090;y+=15)for(let x=-6;x<1930;x+=15){const dd=Math.hypot(x-K.x,(y-K.y)*1.2),a=Math.max(0,.34-dd/2400)*(.4+R()*.6);if(a<.02)continue;c.fillStyle=`rgba(${pal[2]},${a.toFixed(3)})`;c.beginPath();c.arc(x+(R()-.5)*3,y+(R()-.5)*3,1.5,0,7);c.fill()}
 c.save();c.setTransform(1,0,0,1,0,0);const g=document.createElement("canvas").getContext("2d");
 const inn=(x,y)=>g.isPointInPath(P,(x-ox)/k,(y-oy)/k,"evenodd");c.restore();
 c.save();c.translate(ox,oy);c.scale(k,k);c.shadowColor=`rgba(${pal[0]},.9)`;c.shadowBlur=90*u;c.fillStyle=`rgba(${pal[0]},.2)`;c.fill(P,"evenodd");c.restore();
 const st=9.4;for(let y=oy;y<oy+bh*k;y+=st)for(let x=ox+((y/st|0)%2)*st/2;x<ox+bw*k;x+=st){if(!inn(x,y))continue;const t=(y-oy)/(bh*k),v=.62+.38*R(),q=pal[1].map((a,j)=>Math.round((a+(pal[2][j]-a)*t)*v));c.fillStyle=`rgb(${q})`;c.beginPath();c.arc(x,y,3.3+(1-t)*.7,0,7);c.fill()}
 if(extra)extra(c,(x,y)=>[ox+x*k,oy+y*k],k);
 c.setTransform(1,0,0,1,0,0);vignette(c,W,H,.7);
}
const PAD="M40 38h40c14 0 23 9 26 23l5 22c2 10-4 17-13 17-6 0-10-3-13-9l-4-7H39l-4 7c-3 6-7 9-13 9-9 0-15-7-13-17l5-22c3-14 12-23 26-23z";
function sources(c,W,H){lamps(c,W,H,PAD,[120,138,5.2],[[70,190,120],[226,255,232],[54,150,96]],(c,P,k)=>{
 const dot=(x,y,r,col)=>{const p=P(x,y);c.save();c.shadowColor=col;c.shadowBlur=26;c.fillStyle=col;c.beginPath();c.arc(p[0],p[1],r*k,0,7);c.fill();c.restore()};
 c.fillStyle="#07120d";[[37,65,9.5],[83,63,11]].forEach(q=>{const p=P(q[0],q[1]);c.beginPath();c.arc(p[0],p[1],q[2]*k,0,7);c.fill()});
 c.fillStyle="#f2fff6";{const p=P(37,65);c.fillRect(p[0]-2*k,p[1]-6.4*k,4*k,12.8*k);c.fillRect(p[0]-6.4*k,p[1]-2*k,12.8*k,4*k)}
 dot(83,56.6,2.7,"#ffd75a");dot(83,69.4,2.7,"#57e08a");dot(76.6,63,2.7,"#5aa7ff");dot(89.4,63,2.7,"#ff6b5a")})}
/* ---- a wall of apps ---- */
function tiles(c,W,H){
 const u=W/1920;c.scale(u,u);sd=12;c.fillStyle="#04080b";c.fillRect(0,0,1920,1080);c.fillStyle=RG(c,742,300,60,1300,[[0,"#17384a"],[.45,"#0a1a22"],[1,"#04080b"]]);c.fillRect(0,0,1920,1080);
 const C=[["#ff6b5a","#a8271f"],["#ffb347","#b0600f"],["#ffe08a","#c08a1e"],["#57c785","#176b3f"],["#2fd4c0","#0b6e66"],["#5ab0ff","#1b4fa0"],["#8fb3c9","#2f4a5c"],["#f2f5f4","#9fb2b6"]];
 const G2=[(g,s)=>{g.beginPath();g.moveTo(s*.38,s*.28);g.lineTo(s*.72,s*.5);g.lineTo(s*.38,s*.72);g.closePath();g.fill()},(g,s)=>{g.beginPath();g.arc(s*.38,s*.68,s*.1,0,7);g.arc(s*.66,s*.62,s*.1,0,7);g.fill();g.fillRect(s*.44,s*.28,s*.05,s*.4);g.fillRect(s*.71,s*.24,s*.05,s*.38);g.fillRect(s*.44,s*.26,s*.32,s*.08)},(g,s)=>{g.beginPath();g.arc(s*.5,s*.5,s*.24,0,7);g.lineWidth=s*.07;g.stroke();g.beginPath();g.arc(s*.5,s*.5,s*.08,0,7);g.fill()},(g,s)=>{g.beginPath();g.roundRect(s*.28,s*.4,s*.44,s*.34,s*.07);g.fill();g.beginPath();g.arc(s*.5,s*.4,s*.12,Math.PI,0);g.lineWidth=s*.055;g.stroke()},(g,s)=>{g.beginPath();g.arc(s*.4,s*.58,s*.14,0,7);g.arc(s*.56,s*.5,s*.18,0,7);g.arc(s*.68,s*.6,s*.12,0,7);g.fill();g.fillRect(s*.38,s*.58,s*.32,s*.14)},(g,s)=>{g.beginPath();g.moveTo(s*.5,s*.76);g.bezierCurveTo(s*.1,s*.48,s*.3,s*.2,s*.5,s*.4);g.bezierCurveTo(s*.7,s*.2,s*.9,s*.48,s*.5,s*.76);g.fill()},(g,s)=>{[[.32,.32],[.55,.32],[.32,.55],[.55,.55]].forEach(q=>{g.beginPath();g.roundRect(s*q[0],s*q[1],s*.16,s*.16,s*.04);g.fill()})},(g,s)=>{g.beginPath();g.moveTo(s*.5,s*.78);g.bezierCurveTo(s*.2,s*.5,s*.3,s*.22,s*.5,s*.22);g.bezierCurveTo(s*.7,s*.22,s*.8,s*.5,s*.5,s*.78);g.fill();g.save();g.globalCompositeOperation="destination-out";g.beginPath();g.arc(s*.5,s*.42,s*.08,0,7);g.fill();g.restore()}];
 const mk=(i,k)=>{const s=300,v=document.createElement("canvas");v.width=v.height=s;const g=v.getContext("2d"),q=C[i];g.beginPath();g.roundRect(4,4,s-8,s-8,70);g.fillStyle=G(g,0,0,s,s,[[0,q[0]],[1,q[1]]]);g.fill();const im=document.createElement("canvas");im.width=im.height=s;const h=im.getContext("2d");h.fillStyle=h.strokeStyle=i===7?"#14313a":"#fff";G2[k](h,s);g.drawImage(im,0,0);g.beginPath();g.roundRect(4,4,s-8,s-8,70);g.fillStyle=G(g,0,0,0,s,[[0,"rgba(255,255,255,.26)"],[.4,"rgba(255,255,255,0)"]]);g.fill();return v};
 const X0=742,cols=11,rows=4,sz=112,gp=22;
 for(let r=0;r<rows;r++)for(let i=0;i<cols;i++){const a=(i-(cols-1)/2)*.15,a0=a-.066,a1=a+.066,x0=X0+Math.sin(a0)*960,x1=X0+Math.sin(a1)*960,d0=1/(1.02-.7*(1-Math.cos(a0))),d1=1/(1.02-.7*(1-Math.cos(a1))),yy=(y,d)=>292+(y-292)*d,y=20+r*(sz+gp),im=mk((i*3+r*5)%8,(i*5+r*3)%8),w=x1-x0,far=Math.abs(a)/.8;
  for(let s=0;s<w;s++){const t=(s+.5)/w,d=d0+(d1-d0)*t;c.drawImage(im,Math.min(299,t*300),0,1,300,x0+s,yy(y,d),1.6,yy(y+sz,d)-yy(y,d))}
  if(far>.2){c.globalAlpha=Math.min(.6,far*.7);c.fillStyle="#04090c";c.beginPath();c.moveTo(x0-2,yy(y,d0)-2);c.lineTo(x1+2,yy(y,d1)-2);c.lineTo(x1+2,yy(y+sz,d1)+2);c.lineTo(x0-2,yy(y+sz,d0)+2);c.closePath();c.fill();c.globalAlpha=1}}
 const fy=568;c.save();const tmp=document.createElement("canvas");tmp.width=W;tmp.height=H;tmp.getContext("2d").drawImage(c.canvas,0,0);c.beginPath();c.rect(0,fy,1920,1080-fy);c.clip();c.fillStyle="#050b0f";c.fillRect(0,fy,1920,1080);c.save();c.translate(0,2*fy);c.scale(1,-1);c.globalAlpha=.36;c.drawImage(tmp,0,0,1920,1080);c.restore();c.fillStyle=G(c,0,fy,0,fy+400,[[0,"rgba(5,11,15,.2)"],[.55,"rgba(5,11,15,.85)"],[1,"rgba(5,11,15,1)"]]);c.fillRect(0,fy,1920,1080);c.restore();
 c.setTransform(1,0,0,1,0,0);vignette(c,W,H,.74);
}
