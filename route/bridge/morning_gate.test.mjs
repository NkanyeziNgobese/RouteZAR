import test from 'node:test'
import assert from 'node:assert/strict'
import {accepts,dayKey,watchMorning} from './morning_gate.mjs'
const date = '2026-12-16'
const v = {slot:'morning',date,seconds:90,variant:'Priority',complete:true}
test('day changes at midnight SAST',()=>{
  assert.equal(dayKey('2026-12-16T21:59:59Z'),date)
  assert.equal(dayKey('2026-12-16T22:00:00Z'),'2026-12-17')
})
test('all three valid plans unlock',()=>{
  for (const variant of ['Short','Standard','Priority']) assert.ok(accepts({...v,variant},date))
})
test('rejects missing, stale, future, overridden or unrelated completions',()=>{
  for (const bad of [null,{},...['afternoon','reading','evening'].map(slot=>({...v,slot})),
    {...v,date:'2026-12-15'},{...v,date:'2026-12-17'},{...v,seconds:0},
    {...v,variant:'Override'},{...v,complete:false}]) assert.equal(accepts(bad,date),false)
})
test('only connected receipts can release practice, rollover fails closed and listeners detach',()=>{
  let now = Date.parse('2026-12-16T19:00Z'), latest
  const hooks = new Map()
  const stop = watchMorning({now:()=>now,ref:(_,p)=>p,
    onValue:(path,cb,fail)=>{hooks.set(path,{send:v=>cb({val:()=>v}),fail});return ()=>hooks.delete(path)},
    onState:s=>latest=s})
  try {
    const receipt = hooks.get('route_v1/morning/'+date)
    const link = hooks.get('.info/connected')
    receipt.send(v)
    assert.equal(latest.unlocked,false)
    link.send(true)
    assert.equal(latest.unlocked,true)
    link.send(false)
    assert.equal(latest.unlocked,false)
    link.send(true)
    receipt.fail()
    assert.equal(latest.unlocked,false)
    now += 86400000
    link.send(true)
    receipt.send(v)
    assert.equal(latest.unlocked,false)
    assert.equal(latest.date,'2026-12-17')
  } finally {stop()}
  assert.equal(hooks.size,0)
})
