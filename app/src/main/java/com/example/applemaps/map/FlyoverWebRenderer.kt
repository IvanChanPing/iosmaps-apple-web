package com.example.applemaps.map

/**
 * Purpose: render the donor's Flyover mesh and triangle splats inside the browse map's existing GL pass.
 * Invocation: ConsumerMapController injects this before its adapter, then supplies the actual layer camera.
 * Contract: source tiles, shader equations, vertex order, quadtree selection and preload priorities come from
 * FlyoverTileOverlay. Google projection reconstruction is replaced by the shared map-camera transform.
 * Uploads are staged under both time and byte budgets; only a completely uploaded tile can replace a parent.
 * CPU chunks are bounded and discarded on cancellation; native prepared files retain decoded data for revisits.
 * GL state is restored, and custom depth is cleared before the map's later icon/label passes.
 * Verification: JS/Kotlin parsing and real-tile checks precede GitHub build and actual UI/performance acceptance.
 */
internal val FLYOVER_WEB_SCRIPT = """
(() => {
  'use strict';
  if (window.IosFlyoverRenderer) return;
  const LIMITS = Object.freeze({gpu:400000000, ready:64000000, chunk:262144, uploadBytes:2097152,
    uploadMs:2, visible:64, preload:48, requests:6, refine:1000, roof:450, ring:1.6, ahead:0.8});
  const keyOf = k => k.z+'/'+k.x+'/'+k.y;
  const parentOf = k => ({z:k.z-1,x:Math.floor(k.x/2),y:Math.floor(k.y/2)});
  const wrap = x => x-Math.floor(x+0.5);
  const aborted = () => new DOMException('Obsolete tile', 'AbortError');

  // Read only the next upload chunk. Awaiting its upload propagates backpressure to the response stream.
  class TileReader {
    constructor(response, valid) { this.reader=response.body.getReader();this.valid=valid;this.buffer=null;this.offset=0; }
    async read(size) {
      if (!Number.isSafeInteger(size)||size<0) throw Error('Invalid Flyover section size');
      const out=new Uint8Array(size);let offset=0;
      while(offset<size) {
        if(!this.valid())throw aborted();
        if(!this.buffer||this.offset===this.buffer.length) {
          const next=await this.reader.read();if(next.done)throw Error('Truncated Flyover tile');
          this.buffer=next.value;this.offset=0;
        }
        const n=Math.min(size-offset,this.buffer.length-this.offset);
        out.set(this.buffer.subarray(this.offset,this.offset+n),offset);this.offset+=n;offset+=n;
      }
      return out;
    }
    close() { this.buffer=null;return this.reader.cancel().catch(()=>{}); }
  }

  // Purpose: isolate our pass from the map's shaders, bindings and icon/label depth/blend state.
  // Invocation: one snapshot per custom render callback; restore runs even on an upload/draw failure.
  function saveState(gl) {
    const active=gl.getParameter(gl.ACTIVE_TEXTURE);gl.activeTexture(gl.TEXTURE0);
    return {active,texture:gl.getParameter(gl.TEXTURE_BINDING_2D),vao:gl.getParameter(gl.VERTEX_ARRAY_BINDING),
      buffer:gl.getParameter(gl.ARRAY_BUFFER_BINDING),program:gl.getParameter(gl.CURRENT_PROGRAM),
      depth:gl.isEnabled(gl.DEPTH_TEST),blend:gl.isEnabled(gl.BLEND),cull:gl.isEnabled(gl.CULL_FACE),
      depthMask:gl.getParameter(gl.DEPTH_WRITEMASK),depthFunc:gl.getParameter(gl.DEPTH_FUNC),
      clearDepth:gl.getParameter(gl.DEPTH_CLEAR_VALUE),srcRGB:gl.getParameter(gl.BLEND_SRC_RGB),
      dstRGB:gl.getParameter(gl.BLEND_DST_RGB),srcA:gl.getParameter(gl.BLEND_SRC_ALPHA),dstA:gl.getParameter(gl.BLEND_DST_ALPHA),
      alignment:gl.getParameter(gl.UNPACK_ALIGNMENT),flip:gl.getParameter(gl.UNPACK_FLIP_Y_WEBGL),
      premultiply:gl.getParameter(gl.UNPACK_PREMULTIPLY_ALPHA_WEBGL),
      rowLength:gl.getParameter(gl.UNPACK_ROW_LENGTH),skipRows:gl.getParameter(gl.UNPACK_SKIP_ROWS),
      skipPixels:gl.getParameter(gl.UNPACK_SKIP_PIXELS),unpackBuffer:gl.getParameter(gl.PIXEL_UNPACK_BUFFER_BINDING)};
  }
  function restoreState(gl,s,clearDepth) {
    if(clearDepth){gl.depthMask(true);gl.clearDepth(1);gl.clear(gl.DEPTH_BUFFER_BIT);}
    gl.clearDepth(s.clearDepth);gl.depthMask(s.depthMask);gl.depthFunc(s.depthFunc);
    for(const [cap,on] of [[gl.DEPTH_TEST,s.depth],[gl.BLEND,s.blend],[gl.CULL_FACE,s.cull]])on?gl.enable(cap):gl.disable(cap);
    gl.blendFuncSeparate(s.srcRGB,s.dstRGB,s.srcA,s.dstA);
    gl.pixelStorei(gl.UNPACK_ALIGNMENT,s.alignment);gl.pixelStorei(gl.UNPACK_FLIP_Y_WEBGL,s.flip);
    gl.pixelStorei(gl.UNPACK_PREMULTIPLY_ALPHA_WEBGL,s.premultiply);
    gl.pixelStorei(gl.UNPACK_ROW_LENGTH,s.rowLength);gl.pixelStorei(gl.UNPACK_SKIP_ROWS,s.skipRows);gl.pixelStorei(gl.UNPACK_SKIP_PIXELS,s.skipPixels);
    gl.bindBuffer(gl.PIXEL_UNPACK_BUFFER,s.unpackBuffer);
    gl.activeTexture(gl.TEXTURE0);gl.bindTexture(gl.TEXTURE_2D,s.texture);gl.activeTexture(s.active);
    gl.bindVertexArray(s.vao);gl.bindBuffer(gl.ARRAY_BUFFER,s.buffer);gl.useProgram(s.program);
  }

  class IosFlyoverRenderer {
    constructor(env) {
      this.env=env;this.tiles=new Map();this.pending=new Map();this.empty=new Set();this.failures=new Map();
      this.wanted=new Map();this.visible=[];this.jobs=[];this.retired=[];this.gpuBytes=0;this.readyBytes=0;
      this.active=false;this.generation=0;this.lastFrame=null;this.lastPlan=0;this.lastSummary=0;
      this.velocity=[0,0];this.move=null;this.program=null;this.splatProgram=null;this.retryTimer=0;
      this.datum=null;
      this.stats={uploads:0,uploadedBytes:0,submittedSplats:0,meshMs:0,splatMs:0,uploadMs:0,cacheHits:0,preparedHits:0};
      this.queries=[];this.timer=null;this.lastQuery=0;
    }
    static saveState(gl) { return saveState(gl); }
    static restoreState(gl,state,clearDepth) { restoreState(gl,state,clearDepth); }
    static get limits() { return LIMITS; }
    requestFrame() { this.env.requestFrame(); }
    valid(entry) { return this.active&&entry.generation===this.generation&&this.wanted.has(entry.id)&&!entry.controller.signal.aborted; }
    setActive(active) {
      if(this.active===active)return;
      this.active=active;this.lastFrame=null;
      if(!active){this.wanted.clear();this.visible=[];this.env.plan([]);for(const p of this.pending.values())p.controller.abort();
        clearTimeout(this.retryTimer);this.retryTimer=0;this.cancelJobs();this.env.recovered();}
      this.requestFrame();
    }
    cancelJobs() {
      const keep=[];
      for(const job of this.jobs){if(this.valid(job.entry))keep.push(job);else{this.readyBytes-=job.bytes;job.reject(aborted());}}
      this.jobs=keep;
    }
    enqueue(entry,bytes,run) {
      if(!this.valid(entry))return Promise.reject(aborted());
      if(this.readyBytes+bytes>LIMITS.ready)return Promise.reject(Error('Flyover preparation budget reached'));
      return new Promise((resolve,reject)=>{this.readyBytes+=bytes;this.jobs.push({entry,bytes,run,resolve,reject});this.requestFrame();});
    }
    collect(gl) { while(this.retired.length)this.free(gl,this.retired.pop()); }
    free(gl,tile) {
      if(tile.freed)return;tile.freed=true;
      for(const p of tile.parts){gl.deleteVertexArray(p.vao);gl.deleteBuffer(p.vbo);gl.deleteTexture(p.texture);}
      if(tile.splat){gl.deleteVertexArray(tile.splat.vao);gl.deleteBuffer(tile.splat.vbo);}
      this.gpuBytes-=tile.bytes;
    }
    release(gl) {
      this.setActive(false);this.generation++;
      for(const p of this.pending.values())p.controller.abort();this.pending.clear();this.cancelJobs();
      for(const t of this.tiles.values())this.free(gl,t);this.tiles.clear();this.collect(gl);
      if(this.program)gl.deleteProgram(this.program);if(this.splatProgram)gl.deleteProgram(this.splatProgram);
      for(const q of this.queries)gl.deleteQuery(q.query);this.queries=[];
      this.program=null;this.splatProgram=null;this.timer=null;this.gpuBytes=0;this.datum=null;
    }
    compile(gl,vs,fs) {
      const shaders=[];let program=null;
      try {
        for(const [type,src] of [[gl.VERTEX_SHADER,vs],[gl.FRAGMENT_SHADER,fs]]){
          const shader=gl.createShader(type);shaders.push(shader);gl.shaderSource(shader,src);gl.compileShader(shader);
          if(!gl.getShaderParameter(shader,gl.COMPILE_STATUS))throw Error(gl.getShaderInfoLog(shader));
        }
        program=gl.createProgram();for(const shader of shaders)gl.attachShader(program,shader);gl.linkProgram(program);
        if(!gl.getProgramParameter(program,gl.LINK_STATUS))throw Error(gl.getProgramInfoLog(program));return program;
      }catch(error){if(program)gl.deleteProgram(program);throw error;}finally{for(const shader of shaders)gl.deleteShader(shader);}
    }
    initialize(gl) {
      if(this.program&&this.splatProgram)return;
      if(this.program){gl.deleteProgram(this.program);this.program=null;}
      const prefix='#version 300 es\n';
      this.program=this.compile(gl,prefix+`layout(location=0) in vec3 aPos;layout(location=1) in vec2 aUv;
        uniform mat4 uVP;uniform vec2 uOff;uniform float uScale;uniform float uHeight;out vec2 vUv;
        void main(){gl_Position=uVP*vec4(uOff+aPos.xy*uScale,(aPos.z+uHeight)*uScale,1.0);vUv=aUv;}`,
        prefix+`precision mediump float;in vec2 vUv;uniform sampler2D uTex;out vec4 color;
        void main(){color=vec4(texture(uTex,vec2(vUv.x,1.0-vUv.y)).rgb,1.0);}`);
      this.splatProgram=this.compile(gl,prefix+`layout(location=0) in vec3 aPos;layout(location=1) in vec4 aCol;
        uniform mat4 uVP;uniform vec2 uOff;uniform float uScale;uniform float uHeight;out vec4 vCol;out vec3 vBary;
        void main(){gl_Position=uVP*vec4(uOff+aPos.xy*uScale,(aPos.z+uHeight)*uScale,1.0);int k=gl_VertexID%3;
        vBary=vec3(k==0?1.0:0.0,k==1?1.0:0.0,k==2?1.0:0.0);vCol=aCol;}`,
        prefix+`precision highp float;in vec4 vCol;in vec3 vBary;out vec4 color;
        void main(){float p=vBary.x*vBary.y*vBary.z;if(p<=0.0||vCol.a<=0.0)discard;
        color=vec4(vCol.rgb,min(0.99,vCol.a*p*81.0));}`);
      const locations=p=>({vp:gl.getUniformLocation(p,'uVP'),off:gl.getUniformLocation(p,'uOff'),
        scale:gl.getUniformLocation(p,'uScale'),height:gl.getUniformLocation(p,'uHeight'),texture:gl.getUniformLocation(p,'uTex')});
      this.meshLoc=locations(this.program);this.splatLoc=locations(this.splatProgram);
      this.timer=this.env.debug?gl.getExtension('EXT_disjoint_timer_query_webgl2'):null;
    }
    // Same z13..20 screen-size quadtree and 450m roof bounds as the donor, using the actual map matrix.
    select(frame,scale,maxTiles,ahead) {
      const matrix=frame.vp,w=frame.width,h=frame.height;
      const measure=k=>{
        const n=2**k.z,x0=wrap(k.x/n-frame.cx)-(ahead?.[0]||0),y0=1-(k.y+1)/n-frame.cyUp-(ahead?.[1]||0);
        const lat=Math.atan(Math.sinh(Math.PI*(1-2*(k.y+.5)/n)));
        const roof=LIMITS.roof/(40075016.686*Math.cos(lat));const points=[];
        for(const z of [0,roof])for(const x of [x0,x0+1/n])for(const y of [y0,y0+1/n]){
          const p=[];for(let r=0;r<4;r++)p[r]=matrix[r]*x+matrix[4+r]*y+matrix[8+r]*z+matrix[12+r];
          p[0]/=scale;p[1]/=scale;points.push(p);
        }
        for(let axis=0;axis<3;axis++)if(points.every(p=>p[axis]<-p[3])||points.every(p=>p[axis]>p[3]))return -1;
        if(points.every(p=>p[3]<frame.near))return -1;
        if(points.some(p=>p[3]<frame.near))return Infinity;
        let span=0;for(let i=0;i<4;i++)for(let j=i+1;j<4;j++)span=Math.max(span,
          Math.hypot((points[i][0]/points[i][3]-points[j][0]/points[j][3])*w/2,
          (points[i][1]/points[i][3]-points[j][1]/points[j][3])*h/2));
        return span;
      };
      const root=8192,cx=Math.floor(frame.cx*root),cy=Math.floor((1-frame.cyUp)*root),todo=[];
      for(let x=cx-3;x<=cx+3;x++)for(let y=Math.max(0,cy-3);y<=Math.min(root-1,cy+3);y++){
        const k={z:13,x:((x%root)+root)%root,y},span=measure(k);if(span>=0)todo.push({k,span});
      }
      const out=[];let count=todo.length;
      while(todo.length){todo.sort((a,b)=>b.span-a.span);const {k,span}=todo.shift();
        if(k.z>=20||span<=LIMITS.refine||count+3>maxTiles){out.push(k);continue;}
        count--;for(let dx=0;dx<2;dx++)for(let dy=0;dy<2;dy++){
          const child={z:k.z+1,x:k.x*2+dx,y:k.y*2+dy},size=measure(child);if(size>=0){todo.push({k:child,span:size});count++;}
        }
      }
      return out;
    }
    plan(frame,now) {
      const old=this.lastFrame;
      if(old&&now-this.lastPlan<32)return;
      if(old&&Math.abs(wrap(old.cx-frame.cx))<frame.heightWorld*0.00002&&Math.abs(old.cyUp-frame.cyUp)<frame.heightWorld*0.00002&&
        Math.abs(old.heightWorld-frame.heightWorld)<frame.heightWorld*0.00004&&Math.abs(old.pitch-frame.pitch)<0.0001&&
        Math.abs(old.rotation-frame.rotation)<0.0001&&old.width===frame.width&&old.height===frame.height)return;
      this.lastFrame=frame;this.lastPlan=now;
      if(this.move){const dt=(now-this.move.time)/1000;if(dt>0&&dt<.5){
        this.velocity[0]=this.velocity[0]*.6+.4*wrap(frame.cx-this.move.x)/dt;
        this.velocity[1]=this.velocity[1]*.6+.4*(frame.cyUp-this.move.y)/dt;
      }else this.velocity=[0,0];}
      this.move={x:frame.cx,y:frame.cyUp,time:now};
      this.visible=this.select(frame,1,LIMITS.visible,null);
      this.stats.cacheHits+=this.visible.filter(k=>this.tiles.get(keyOf(k))?.ready).length;
      const parents=new Map();for(const k of this.visible){let p=k;for(let i=0;i<3&&p.z>13;i++){p=parentOf(p);parents.set(keyOf(p),p);}}
      const ahead=this.velocity.map(v=>Math.max(-3*frame.distance,Math.min(3*frame.distance,v*LIMITS.ahead)));
      const preload=this.select(frame,1,LIMITS.visible,ahead).concat(this.select(frame,LIMITS.ring,LIMITS.visible+LIMITS.preload,null));
      const wanted=new Map();let rank=0;
      for(const k of [...parents.values()].sort((a,b)=>a.z-b.z))wanted.set(keyOf(k),{k,tier:0,rank:rank++});
      for(const k of this.visible)wanted.set(keyOf(k),{k,tier:1,rank:rank++});
      let extra=0;for(const k of preload){const id=keyOf(k);if(!wanted.has(id)&&extra++<LIMITS.preload)wanted.set(id,{k,tier:2,rank:rank++});}
      this.wanted=wanted;this.env.plan([...wanted.keys()]);
      for(const [id,p] of this.pending)if(!wanted.has(id))p.controller.abort();
      for(const id of this.empty)if(!wanted.has(id))this.empty.delete(id);
      for(const id of this.failures.keys())if(!wanted.has(id))this.failures.delete(id);
      this.cancelJobs();
    }
    drawList() {
      const chosen=new Map();
      for(const k of this.visible){let p=k,t=this.tiles.get(keyOf(p));
        if(this.empty.has(keyOf(k)))continue;
        for(let i=0;!t?.ready&&i<3&&p.z>13;i++){p=parentOf(p);t=this.tiles.get(keyOf(p));}
        if(t?.ready)chosen.set(t.id,t);
      }
      return [...chosen.values()].filter(t=>{let p=t.key;for(let i=0;i<3&&p.z>13;i++){p=parentOf(p);if(chosen.has(keyOf(p)))return false;}return true;});
    }
    pump() {
      if(!this.active)return;
      const now=performance.now();
      for(const [id,item] of this.wanted){
        if(this.pending.size>=LIMITS.requests)break;
        if(this.tiles.get(id)?.ready||this.pending.has(id)||this.empty.has(id)||(this.failures.get(id)||0)>now)continue;
        const entry={id,key:item.k,generation:this.generation,controller:new AbortController(),tile:null};this.pending.set(id,entry);
        this.load(entry).catch(error=>{
          if(entry.tile&&!entry.tile.ready){if(this.tiles.get(id)===entry.tile)this.tiles.delete(id);this.retired.push(entry.tile);}
          if(error.name!=='AbortError'&&this.valid(entry)){
            this.failures.set(id,performance.now()+5000);this.env.error(String(error.message||error));
            if(!this.retryTimer)this.retryTimer=setTimeout(()=>{this.retryTimer=0;this.requestFrame();},5000);
          }
        }).finally(()=>{if(this.pending.get(id)===entry)this.pending.delete(id);this.requestFrame();});
      }
      // Re-arm the next outstanding retry even if an earlier retry succeeded and the camera is stationary.
      const next=Math.min(...[...this.failures].filter(([id,time])=>this.wanted.has(id)&&time>now).map(([,time])=>time));
      if(Number.isFinite(next)&&!this.retryTimer)this.retryTimer=setTimeout(()=>{this.retryTimer=0;this.requestFrame();},next-now);
    }
    reserve(gl,bytes) {
      if(bytes>LIMITS.gpu)throw Error('Flyover tile exceeds available GPU cache');
      const protectedKeys=new Set(this.drawList().map(t=>t.id));
      const victims=[...this.tiles.values()].filter(t=>t.ready&&!protectedKeys.has(t.id)).sort((a,b)=>a.used-b.used);
      for(const t of victims){if(this.gpuBytes+bytes<=LIMITS.gpu)break;this.tiles.delete(t.id);this.free(gl,t);}
      if(this.gpuBytes+bytes>LIMITS.gpu)throw Error('Flyover GPU cache is retaining visible parent coverage');
      this.gpuBytes+=bytes;
    }
    allocate(gl,entry,meta) {
      this.reserve(gl,meta.bytes);
      const tile={id:entry.id,key:entry.key,lat:meta.lat,lon:meta.lon,ground:meta.ground,parts:[],splat:null,bytes:meta.bytes,ready:false,used:performance.now(),freed:false};
      entry.tile=tile;this.tiles.set(tile.id,tile);
      return tile;
    }
    makeBuffer(gl,count,stride,color) {
        const vao=gl.createVertexArray(),vbo=gl.createBuffer();gl.bindVertexArray(vao);gl.bindBuffer(gl.ARRAY_BUFFER,vbo);
        gl.bufferData(gl.ARRAY_BUFFER,count*stride,gl.STATIC_DRAW);gl.enableVertexAttribArray(0);gl.vertexAttribPointer(0,3,gl.FLOAT,false,stride,0);
        gl.enableVertexAttribArray(1);gl.vertexAttribPointer(1,color?4:2,color?gl.UNSIGNED_BYTE:gl.FLOAT,color,stride,12);
        return {vao,vbo,count};
    }
    allocatePart(gl,tile,part) {
        if(part.width>gl.getParameter(gl.MAX_TEXTURE_SIZE)||part.height>gl.getParameter(gl.MAX_TEXTURE_SIZE))throw Error('Flyover atlas exceeds GPU texture size');
        const p=this.makeBuffer(gl,part.count,20,false);tile.parts.push(p);p.width=part.width;p.height=part.height;
        p.texture=gl.createTexture();gl.activeTexture(gl.TEXTURE0);gl.bindTexture(gl.TEXTURE_2D,p.texture);
        gl.texStorage2D(gl.TEXTURE_2D,1+Math.floor(Math.log2(Math.max(p.width,p.height))),gl.RGBA8,p.width,p.height);
        gl.texParameteri(gl.TEXTURE_2D,gl.TEXTURE_MIN_FILTER,gl.LINEAR_MIPMAP_LINEAR);gl.texParameteri(gl.TEXTURE_2D,gl.TEXTURE_MAG_FILTER,gl.LINEAR);
        gl.texParameteri(gl.TEXTURE_2D,gl.TEXTURE_WRAP_S,gl.CLAMP_TO_EDGE);gl.texParameteri(gl.TEXTURE_2D,gl.TEXTURE_WRAP_T,gl.CLAMP_TO_EDGE);
        return p;
    }
    async load(entry) {
      const response=await fetch('/__iosmaps/flyover/'+entry.id,{signal:entry.controller.signal,cache:'no-store'});
      if(!this.valid(entry))throw aborted();
      if(response.status===204){this.empty.add(entry.id);return;}
      if(response.status===409)throw aborted();
      if(!response.ok)throw Error('Flyover tile unavailable (HTTP '+response.status+')');
      if(response.headers.get('X-Flyover-Prepared')==='hit')this.stats.preparedHits++;
      const reader=new TileReader(response,()=>this.valid(entry));
      try {
        const header=new DataView((await reader.read(48)).buffer);
        if(header.getUint32(0,true)!==0x31574c46||header.getUint32(4,true)!==2)throw Error('Unsupported Flyover tile format');
        const count=header.getUint32(24,true),splats=header.getUint32(28,true),bytes=header.getUint32(32,true)+header.getUint32(36,true)*4294967296;
        const meta={lat:header.getFloat64(8,true),lon:header.getFloat64(16,true),ground:header.getFloat64(40,true),splats,bytes,parts:[]};
        if(!Number.isFinite(meta.lat)||!Number.isFinite(meta.lon)||!Number.isFinite(meta.ground)||!Number.isSafeInteger(bytes)||bytes>LIMITS.gpu||splats%3)throw Error('Invalid Flyover tile metadata');
        // Height identities use eight bits at z17, expanded by at most8 at supported z20: at most2048 parts.
        if(count>2048)throw Error('Invalid Flyover part count');
        const info=new DataView((await reader.read(count*12)).buffer);
        for(let i=0;i<count;i++){const p={count:info.getUint32(i*12,true),width:info.getUint32(i*12+4,true),height:info.getUint32(i*12+8,true)};
          if(!p.width||!p.height||p.count%3||p.count*20>bytes||p.width*p.height*4>bytes)throw Error('Invalid Flyover part metadata');meta.parts.push(p);}
        const tile=await this.enqueue(entry,0,gl=>this.allocate(gl,entry,meta));
        const uploadBuffer=async(part,stride)=>{
          const total=part.count*stride,step=Math.floor(LIMITS.chunk/stride)*stride;
          for(let offset=0;offset<total;offset+=step){const data=await reader.read(Math.min(step,total-offset));
            await this.enqueue(entry,data.byteLength,gl=>{gl.bindBuffer(gl.ARRAY_BUFFER,part.vbo);gl.bufferSubData(gl.ARRAY_BUFFER,offset,data);});}
        };
        for(const part of meta.parts){
          const p=await this.enqueue(entry,0,gl=>this.allocatePart(gl,tile,part));
          await uploadBuffer(p,20);
          const rows=Math.max(1,Math.floor(LIMITS.chunk/(p.width*4)));
          for(let y=0;y<p.height;y+=rows){const height=Math.min(rows,p.height-y),data=await reader.read(p.width*height*4);
            await this.enqueue(entry,data.byteLength,gl=>{
              gl.bindBuffer(gl.PIXEL_UNPACK_BUFFER,null);gl.pixelStorei(gl.UNPACK_ALIGNMENT,1);gl.pixelStorei(gl.UNPACK_FLIP_Y_WEBGL,false);
              gl.pixelStorei(gl.UNPACK_PREMULTIPLY_ALPHA_WEBGL,false);gl.pixelStorei(gl.UNPACK_ROW_LENGTH,0);
              gl.pixelStorei(gl.UNPACK_SKIP_ROWS,0);gl.pixelStorei(gl.UNPACK_SKIP_PIXELS,0);
              gl.activeTexture(gl.TEXTURE0);gl.bindTexture(gl.TEXTURE_2D,p.texture);
              gl.texSubImage2D(gl.TEXTURE_2D,0,0,y,p.width,height,gl.RGBA,gl.UNSIGNED_BYTE,data);
            });
          }
          await this.enqueue(entry,0,gl=>{gl.bindTexture(gl.TEXTURE_2D,p.texture);gl.generateMipmap(gl.TEXTURE_2D);});
        }
        if(meta.splats){tile.splat=await this.enqueue(entry,0,gl=>this.makeBuffer(gl,meta.splats,16,true));await uploadBuffer(tile.splat,16);}
        if(!this.valid(entry))throw aborted();
        tile.ready=true;tile.used=performance.now();this.failures.delete(entry.id);this.env.recovered();this.requestFrame();
      }finally{await reader.close();}
    }
    uploads(gl) {
      const start=performance.now();let bytes=0;
      this.jobs.sort((a,b)=>(this.wanted.get(a.entry.id)?.rank??Infinity)-(this.wanted.get(b.entry.id)?.rank??Infinity));
      while(this.jobs.length&&performance.now()-start<LIMITS.uploadMs){
        const job=this.jobs[0];if(bytes+job.bytes>LIMITS.uploadBytes)break;
        this.jobs.shift();this.readyBytes-=job.bytes;
        if(!this.valid(job.entry)){job.reject(aborted());continue;}
        try{const result=job.run(gl);job.resolve(result);bytes+=job.bytes;this.stats.uploads++;}catch(error){job.reject(error);}
      }
      this.stats.uploadedBytes+=bytes;this.stats.uploadMs+=performance.now()-start;
      if(this.jobs.length)this.requestFrame();
    }
    // Purpose/Invocation: Claude prJQ's shared height reference, latched before both draw passes.
    // Contract: pick the nearest drawn tile in tile-size units, favouring finer LOD at equal distance;
    // retain it until the target moves5km. One datum applies to every tile, including cached ancestors.
    // Visual: remove vertical steps between neighbours/LODs without shifting each tile independently.
    // Verification: real tile ground/vertex accounting and actual WebGL shader checks; phone UI separate.
    latchDatum(frame,tiles) {
      const lat=Math.atan(Math.sinh(Math.PI*(2*frame.cyUp-1)))*180/Math.PI,lon=frame.cx*360-180;
      const mLon=111320*Math.cos(lat*Math.PI/180),relatchMeters=5000;
      if(this.datum&&Math.hypot((lat-this.datum.lat)*111320,wrap((lon-this.datum.lon)/360)*360*mLon)<relatchMeters)return;
      let best=null,score=Infinity;
      for(const tile of tiles){
        const meters=40075016.686*Math.cos(lat*Math.PI/180)/2**tile.key.z;
        const candidate=Math.hypot((tile.lat-lat)*111320,wrap((tile.lon-lon)/360)*360*mLon)/meters-tile.key.z*0.001;
        if(candidate<score){score=candidate;best=tile;}
      }
      if(best)this.datum={ground:best.ground,lat,lon};
    }
    uniformTile(gl,loc,frame,tile) {
      const yUp=1-(1-Math.log(Math.tan(Math.PI/4+tile.lat*Math.PI/360))/Math.PI)/2;
      gl.uniform2f(loc.off,wrap((tile.lon+180)/360-frame.cx),yUp-frame.cyUp);
      gl.uniform1f(loc.scale,1/(40075016.686*Math.cos(tile.lat*Math.PI/180)));
      gl.uniform1f(loc.height,this.datum?tile.ground-this.datum.ground:0);
    }
    beginQuery(gl,kind,now) {
      if(!this.timer||this.queries.length>=8||now-this.lastQuery<1000)return null;
      const query=gl.createQuery();gl.beginQuery(this.timer.TIME_ELAPSED_EXT,query);return {query,kind};
    }
    endQuery(gl,item) { if(item){gl.endQuery(this.timer.TIME_ELAPSED_EXT);this.queries.push(item);} }
    pollQueries(gl) {
      if(!this.timer)return;
      const disjoint=gl.getParameter(this.timer.GPU_DISJOINT_EXT),keep=[];
      for(const item of this.queries){if(gl.getQueryParameter(item.query,gl.QUERY_RESULT_AVAILABLE)){
        if(!disjoint)this.stats[item.kind]=gl.getQueryParameter(item.query,gl.QUERY_RESULT)/1000000;
        gl.deleteQuery(item.query);
      }else keep.push(item);}this.queries=keep;
    }
    render(gl,frame,now) {
      if(!this.active)return;
      this.initialize(gl);this.plan(frame,now);this.pump();this.uploads(gl);
      const tiles=this.drawList();this.latchDatum(frame,tiles);gl.enable(gl.DEPTH_TEST);gl.depthFunc(gl.LEQUAL);gl.depthMask(true);
      gl.clearDepth(1);gl.clear(gl.DEPTH_BUFFER_BIT);gl.disable(gl.CULL_FACE);gl.disable(gl.BLEND);
      gl.useProgram(this.program);gl.uniformMatrix4fv(this.meshLoc.vp,false,new Float32Array(frame.vp));
      gl.activeTexture(gl.TEXTURE0);gl.uniform1i(this.meshLoc.texture,0);
      const meshQuery=this.beginQuery(gl,'meshMs',now);
      for(const t of tiles){t.used=now;this.uniformTile(gl,this.meshLoc,frame,t);
        for(const p of t.parts){gl.bindVertexArray(p.vao);gl.bindTexture(gl.TEXTURE_2D,p.texture);gl.drawArrays(gl.TRIANGLES,0,p.count);}}
      this.endQuery(gl,meshQuery);
      gl.useProgram(this.splatProgram);gl.uniformMatrix4fv(this.splatLoc.vp,false,new Float32Array(frame.vp));
      gl.enable(gl.BLEND);gl.blendFuncSeparate(gl.SRC_ALPHA,gl.ONE_MINUS_SRC_ALPHA,gl.ONE,gl.ONE_MINUS_SRC_ALPHA);gl.depthMask(false);
      const splatQuery=this.beginQuery(gl,'splatMs',now);let submitted=0;
      for(const t of tiles)if(t.splat){this.uniformTile(gl,this.splatLoc,frame,t);gl.bindVertexArray(t.splat.vao);gl.drawArrays(gl.TRIANGLES,0,t.splat.count);submitted+=t.splat.count/3;}
      this.endQuery(gl,splatQuery);if(meshQuery||splatQuery)this.lastQuery=now;
      this.stats.submittedSplats=submitted;
      if(this.env.debug&&now-this.lastSummary>=2000){this.lastSummary=now;this.pollQueries(gl);
        this.env.report(JSON.stringify({...this.stats,gpuBytes:this.gpuBytes,readyBytes:this.readyBytes,tiles:tiles.length,pending:this.pending.size,jobs:this.jobs.length}));
        this.stats.uploads=0;this.stats.uploadedBytes=0;this.stats.uploadMs=0;
      }
    }
  }
  window.IosFlyoverRenderer=IosFlyoverRenderer;
})()
""".trimIndent()
