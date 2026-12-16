// Supply the modular Firebase Database ref/onValue functions and a signed-in reader.
// This observer owns no review or completion actions.
export function dayKey(now = Date.now()) {
  return new Intl.DateTimeFormat('sv-SE', {timeZone:'Africa/Johannesburg',
    year:'numeric',month:'2-digit',day:'2-digit'}).format(new Date(now))
}
export function accepts(value, today) {
  return value?.slot === 'morning' && value.date === today && value.complete === true &&
    Number.isInteger(value.seconds) && value.seconds > 0 &&
    ['Standard','Short','Priority'].includes(value.variant)
}
export function watchMorning({db, ref, onValue, onState, now = Date.now}) {
  let day, stop, connection = false, receipt, closed = false
  const publish = () => {
    if (!closed) onState({date:day, connected:connection,
      unlocked:connection && day===dayKey(now()) && accepts(receipt,day)})
  }
  function refresh() {
    const date = dayKey(now())
    if (day === date || closed) return
    stop?.()
    day = date
    receipt = null
    publish()
    stop = onValue(ref(db,'route_v1/morning/'+date), s => {
      if (day === date) { receipt = s.val(); publish() }
    }, () => { if (day === date) { receipt = null; publish() } })
  }
  refresh()
  const disconnect = onValue(ref(db,'.info/connected'), s => {
    connection = s.val() === true
    refresh()
    publish()
  }, () => { connection = false; publish() })
  const interval = setInterval(refresh,1000)
  globalThis.addEventListener?.('focus',refresh)
  return () => {
    closed = true
    clearInterval(interval)
    globalThis.removeEventListener?.('focus',refresh)
    stop?.()
    disconnect()
  }
}
