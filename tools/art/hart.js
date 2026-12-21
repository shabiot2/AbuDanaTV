let hSeed=0,HPTS=null;
function hRnd(){hSeed|=0;hSeed=hSeed+0x6D2B79F5|0;let t=Math.imul(hSeed^hSeed>>>15,1|hSeed);t=t+Math.imul(t^t>>>7,61|t)^t;return((t^t>>>14)>>>0)/4294967296}
function hartPts(){
 if(HPTS)return HPTS;hSeed=1447;const K={x:1280,y:760},k=.5,per=(rx,ry)=>2*Math.PI*Math.sqrt((rx*rx+ry*ry)/2),gB=[],gF=[],gH=[],dB=[],dF=[],wB=[],wF=[];
 for(let r=1012,i=0;r<=1590;r+=26,i++){const t=(r-1012)/578,ry=r*k,sp=15+t*10,N=Math.floor(per(r,ry)/sp),off=hRnd()*6.28;
  for(let j=0;j<N;j++){const a=off+j*6.2832/N,x=K.x+r*Math.cos(a),y=K.y+ry*Math.sin(a);
   if(x<-20||x>2580||y<-20||y>1460)continue;if(hRnd()<.18)continue;
   if(i%4===0&&hRnd()<.5)gH.push(x,y);else(y<K.y?gB:gF).push(x,y)}}
 for(let r=212,i=0;r<=880;r+=11.5,i++){const t=(r-212)/668,ry=r*k,sp=8.4+t*6.5,N=Math.floor(per(r,ry)/sp),off=hRnd()*6.28,ph=hRnd()*6.28;
  for(let j=0;j<N;j++){const a=off+(j+hRnd()*.85)*6.2832/N,dens=.78+.22*Math.sin(3*a+ph)-(t>.84?(t-.84)*5:0);
   if(hRnd()>dens)continue;const rr=r+(hRnd()-.5)*6,x=K.x+rr*Math.cos(a),y=K.y+rr*k*Math.sin(a),fr=y>=K.y;
   if(hRnd()<.6)(fr?dF:dB).push(x,y);else(fr?wF:wB).push(x,y)}}
 return HPTS={gB,gF,gH,dB,dF,wB,wF};
}
function drawHart(cv,w,h,kx,ky,f,q,grade){
 cv.width=Math.round(w*q);cv.height=Math.round(h*q);
 const c=cv.getContext("2d"),P=hartPts(),K={x:1280,y:760},z=q*f;
 c.fillStyle="#05070F";c.fillRect(0,0,cv.width,cv.height);
 c.setTransform(z,0,0,z,q*kx-1280*z,q*ky-760*z);
 const lin=(x0,y0,x1,y1,st)=>{const g=c.createLinearGradient(x0,y0,x1,y1);st.forEach(s=>g.addColorStop(s[0],s[1]));return g};
 c.fillStyle=lin(0,0,0,1440,[[0,"#05070F"],[.45,"#100E12"],[1,"#191411"]]);c.fillRect(-3000,-3000,8560,7440);
 const ell=(rx,ry,fill)=>{c.save();c.translate(K.x,K.y);c.scale(1,ry/rx);c.beginPath();c.arc(0,0,rx,0,6.2832);
  if(Array.isArray(fill)){const g=c.createRadialGradient(0,0,0,0,0,rx);fill.forEach(s=>g.addColorStop(s[0],s[1]));c.fillStyle=g}else c.fillStyle=fill;c.fill();c.restore()};
 const ring=(rx,ry,col,lw,dash,round)=>{c.beginPath();c.ellipse(K.x,K.y,rx,ry,0,0,6.2832);c.strokeStyle=col;c.lineWidth=lw;c.setLineDash(dash||[]);c.lineCap=round?"round":"butt";c.stroke();c.setLineDash([])};
 const dots=(a,col,d)=>{c.fillStyle=col;c.beginPath();const r=d/2;for(let i=0;i<a.length;i+=2){c.moveTo(a[i]+r,a[i+1]);c.arc(a[i],a[i+1],r,0,6.2832)}c.fill()};
 ell(1600,800,[[0,"#3A2E24"],[.62,"#211A15"],[1,"#0E0B0A"]]);
 dots(P.gB,"rgba(255,196,110,.62)",3.6);dots(P.gF,"rgba(255,196,110,.7)",5.2);dots(P.gH,"rgba(255,231,184,.95)",4.6);
 ell(1600,800,[[0,"rgba(255,180,90,0)"],[.6,"rgba(255,180,90,.1)"],[.85,"rgba(255,180,90,.04)"],[1,"rgba(255,180,90,0)"]]);
 ell(1000,500,"#1F1915");
 ring(962,481,"rgba(234,220,194,.95)",30,[15,9]);ring(990,495,"rgba(255,220,160,.9)",6,[.5,24],1);ring(918,459,"rgba(217,198,165,.92)",17,[.5,27],1);
 ell(888,444,[[0,"#FFFFFF"],[.42,"#F4EDE0"],[.8,"#D3C3A6"],[1,"#9C8B70"]]);
 ell(620,310,[[0,"rgba(255,255,255,.9)"],[1,"rgba(255,255,255,0)"]]);
 dots(P.dB,"rgba(44,47,56,.8)",5);dots(P.dF,"rgba(44,47,56,.84)",6.8);dots(P.wB,"rgba(255,255,255,.96)",4.4);dots(P.wF,"rgba(255,255,255,.98)",5.8);
 for(let r=240,i=0;r<=820;r+=46,i++)ring(r,r*.5,"rgba(255,255,255,.16)",3,[26+i*2,18+(i%3)*7]);
 const blurEll=(x,y,rx,ry,col,b)=>{c.save();try{c.filter=`blur(${(b*z).toFixed(1)}px)`}catch(e){}c.beginPath();c.ellipse(x,y,rx,ry,0,0,6.2832);c.fillStyle=col;c.fill();c.restore()};
 blurEll(K.x+196,K.y+118,42,23,"rgba(255,217,138,.45)",12);
 c.beginPath();c.ellipse(K.x+196,K.y+118,15,9,0,0,6.2832);c.fillStyle=lin(K.x+181,0,K.x+211,0,[[0,"#B48A2E"],[.5,"#FFE7A6"],[1,"#B48A2E"]]);c.fill();
 blurEll(K.x,K.y,196,74,"rgba(0,0,0,.26)",26);
 const s=1.32,X=x=>K.x+(x-150)*s,Y=y=>K.y+(y-210)*s;
 const path=p=>{c.beginPath();for(let i=0;i<p.length;i+=2){if(i)c.lineTo(X(p[i]),Y(p[i+1]));else c.moveTo(X(p[i]),Y(p[i+1]))}};
 const poly=(p,fill)=>{path(p);c.closePath();c.fillStyle=fill;c.fill()};
 const gold=(x0,x1)=>lin(X(x0),0,X(x1),0,[[0,"#A9822C"],[.5,"#F6DC8E"],[1,"#C39B3C"]]);
 poly([55,210,150,257.5,150,141.5,55,94],lin(0,Y(94),0,Y(257.5),[[0,"#1B1B21"],[1,"#0A0A0D"]]));
 poly([150,257.5,245,210,245,94,150,141.5],lin(0,Y(94),0,Y(257.5),[[0,"#2A2A33"],[1,"#121216"]]));
 poly([55,94,150,141.5,245,94,150,46.5],"#30303A");
 poly([55,133.4,150,180.9,150,169.3,55,121.8],gold(55,150));poly([150,180.9,245,133.4,245,121.8,150,169.3],gold(150,245));
 poly([167.1,229.25,184.2,220.7,184.2,172,167.1,180.55],gold(167.1,184.2));
 const line=(p,col,lw,dash)=>{path(p);c.strokeStyle=col;c.lineWidth=lw*s;c.setLineDash(dash?dash.map(v=>v*s):[]);c.lineCap="butt";c.stroke();c.setLineDash([])};
 line([55,127.6,150,175.1,245,127.6],"#7A5A16",1.6,[5,4]);line([150,141.5,150,257.5],"#3C3C47",1.2);line([55,94,150,141.5,245,94],"#4E4E5A",1.2);
 c.save();c.translate(1280,720);c.scale(1,720/1280);const vg=c.createRadialGradient(0,0,0,0,0,1280);vg.addColorStop(0,"rgba(0,0,0,0)");vg.addColorStop(.52,"rgba(0,0,0,0)");vg.addColorStop(1,"rgba(0,0,0,.7)");c.fillStyle=vg;c.fillRect(-1280,-1280,2560,2560);c.restore();
 c.setTransform(1,0,0,1,0,0);if(grade){c.fillStyle=grade;c.fillRect(0,0,cv.width,cv.height)}
}
