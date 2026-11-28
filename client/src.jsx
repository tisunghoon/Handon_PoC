import React, {useEffect, useState} from 'react'
import {createRoot} from 'react-dom/client'
import {Capacitor, registerPlugin} from '@capacitor/core'
import './style.css'

const bridge = registerPlugin('HandSession')
const native = Capacitor.isNativePlatform()
const saved = JSON.parse(sessionStorage.getItem('session') || 'null')
const labels = {IDLE:'손 내밀기', OFFERED:'손을 내밀었어요', RECEIVED:'잡아주기', HELD:'손을 맞잡았어요'}

function App() {
  const [session, setSession] = useState(saved)
  const [me, setMe] = useState(null)
  const [hand, setHand] = useState(null)
  const [invite, setInvite] = useState(new URLSearchParams(location.search).get('invite') || '')
  const [inviter, setInviter] = useState('')
  const [notice, setNotice] = useState('')
  const [busy, setBusy] = useState(false)
  const [equipment,setEquipment] = useState(null)
  useEffect(() => { if (native) bridge.load().then(s => {if(s.token) setSession(s)}).catch(e=>setNotice(e.message)) }, [])
  useEffect(()=>{
    if (!native) return
    const receive=()=>bridge.pendingInvite().then(({invite,notice})=>{if(invite) setInvite(invite);if(notice) setNotice(notice)}).catch(e=>setNotice(e.message))
    receive()
    window.addEventListener('focus',receive)
    return ()=>window.removeEventListener('focus',receive)
  },[])
  async function api(path, method='GET', body, key) {
    const headers = {Authorization:'Bearer '+session.token}
    if (body) headers['Content-Type']='application/json'
    if (key) headers['Idempotency-Key']=key
    const res=await fetch(session.origin+path,{method,headers,body:body?JSON.stringify(body):undefined})
    const payload=await res.text()
    const data=payload?JSON.parse(payload):null
    if(!res.ok) throw Object.assign(new Error(data?.errorName || '요청 실패'),{status:res.status})
    return data
  }
  async function refresh(){
    const identity=await api('/api/me')
    setMe(identity)
    if(native) setEquipment(await bridge.equipment())
    setHand(identity.peer ? await api('/api/hand') : null)
  }
  useEffect(()=>{
    if(!session) return
    const tick=()=>refresh().catch(e=>setNotice(e.message))
    tick()
    window.addEventListener('focus',tick)
    return ()=>window.removeEventListener('focus',tick)
  },[session])
  async function act(fn) {
    setBusy(true); setNotice('')
    try { await fn() } catch(e){setNotice(e.message)} finally {setBusy(false)}
  }
  async function connect(e){
    e.preventDefault()
    const fields=new FormData(e.target)
    const url=new URL(fields.get('origin'))
    if(url.protocol!=='https:' && !(url.protocol==='http:' && ['localhost','127.0.0.1'].includes(url.hostname))) throw Error('HTTPS 서버 주소가 필요합니다.')
    const s={origin:url.origin,token:fields.get('token').trim()}
    if(native) await bridge.save(s)
    else sessionStorage.setItem('session',JSON.stringify(s))
    setSession(s)
  }
  async function submit(){
    const pendingKey='pending:'+session.origin+':'+me.actor
    let pending=JSON.parse(localStorage.getItem(pendingKey)||'null')
    if(!pending){
      const grasp=hand.state==='RECEIVED'
      pending={key:crypto.randomUUID(),action:grasp?'grasp':'offer',body:{baseRevision:hand.revision,handId:grasp?hand.handId:null}}
      localStorage.setItem(pendingKey,JSON.stringify(pending))
    }
    try {await api('/api/hand/'+pending.action,'POST',pending.body,pending.key)}
    catch(e){if(e.status && e.status<500) localStorage.removeItem(pendingKey); throw e}
    localStorage.removeItem(pendingKey)
    await refresh()
  }
  return <article><h1>손 내밀기</h1>{!session ? <form onSubmit={e=>{e.preventDefault();act(()=>connect(e))}}>
    <label>시험 서버<input name="origin" type="url" defaultValue={import.meta.env.VITE_API_ORIGIN || ''} required/></label>
    <label>시험 계정 키<input name="token" type="password" required/></label><button disabled={busy}>연결하기</button>
  </form>:<fieldset disabled={busy}>
    {me && <p>시험 계정 {me.actor}{me.peer?' · 연결 상대 '+me.peer:' · 연결 대기'}</p>}
    {equipment && <details><summary>기기 준비 상태</summary>
      <p>{equipment.activated?(equipment.paired?'워치 페어링 확인':'워치 페어링 없음'):'워치 연결 확인 중'}</p>
      <p>{equipment.watchInstalled?'워치 앱 설치 확인':'워치 앱 설치 미확인'}</p>
      {equipment.watchReport && <p>워치 직접 조회 · watchOS {equipment.watchReport.os} · {equipment.watchReport.state} · 버전 {equipment.watchReport.revision} · {equipment.watchReport.at}</p>}
      <p>iPhone 위젯 {equipment.widgetCount < 0 ? '조회 실패' : equipment.widgetCount+'개'} {equipment.families?.join(', ')} · 알림 {['미요청','거부','허용','임시 허용','임시 앱'][equipment.notificationStatus] || '미확인'}</p>
    </details>}
    {me && !me.peer && <><button onClick={()=>act(async()=>{setInvite('handon://invite/'+(await api('/api/invites','POST')).invite);setInviter('')})}>초대 만들기</button>
      <label>초대 링크 또는 코드<input value={invite} onChange={e=>{setInvite(e.target.value);setInviter('')}}/></label>
      <button onClick={()=>act(async()=>{const code=invite.startsWith('handon://invite/')?new URL(invite).pathname.slice(1):invite.includes('?invite=')?new URL(invite).searchParams.get('invite'):invite;setInvite(code);setInviter((await api('/api/invites/'+encodeURIComponent(code))).inviter)})}>초대자 확인</button>
      {inviter && inviter!==me.actor && <button onClick={()=>act(async()=>{await api('/api/invites/'+invite+'/accept','POST');await refresh()})}>{inviter}의 초대 수락</button>}</>}
    {hand && <section><span aria-hidden="true">{hand.state==='HELD'?'🤝':'🫴'}</span><button disabled={!['IDLE','RECEIVED'].includes(hand.state)} onClick={()=>act(submit)}>{labels[hand.state]}</button></section>}
    {me && <label><input type="checkbox" checked={me.notifications} onChange={e=>{const enabled=e.target.checked;act(async()=>{if(native && enabled && !(await bridge.authorize()).allowed) setNotice('기기에서 알림 권한을 허용해야 표시됩니다.');await api('/api/preferences?enabled='+enabled,'PUT');await refresh()})}}/> 손 알림 받기</label>}
    <button onClick={()=>act(refresh)}>새로고침</button>
    <button onClick={()=>act(async()=>{if(native){await api('/api/device','DELETE');await bridge.clear();}sessionStorage.removeItem('session');setSession(null);setMe(null);setHand(null)})}>계정 나가기</button>
  </fieldset>}{notice && <p role="alert">{notice}</p>}</article>
}
createRoot(document.getElementById('root')).render(<App/>)
