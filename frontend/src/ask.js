// 앱 안 확인 창. window.confirm·prompt는 앱 안 브라우저나 "추가 대화상자 차단"에서 창 없이 바로 취소로 답해, 눌러도 아무 일이 없어 보인다.
function open(message, withInput) {
  return new Promise((resolve) => {
    const d = document.createElement('dialog')
    d.className = 'ask'
    d.innerHTML = `<form method="dialog"><p id="askmsg"></p>${withInput ? '<input class="field strong" aria-labelledby="askmsg">' : ''}
      <div><button type="button" class="btn ghost"></button><button class="btn" value="ok"></button></div></form>`
    d.setAttribute('aria-labelledby', 'askmsg')
    d.querySelector('p').textContent = message
    const [no, yes] = d.querySelectorAll('button')
    no.textContent = withInput ? '그만두기' : '아니요'
    yes.textContent = withInput ? '확인' : '네'
    no.onclick = () => d.close()
    d.onclose = () => {
      const ok = d.returnValue === 'ok'
      resolve(withInput ? (ok ? d.querySelector('input').value : null) : ok)
      d.remove()
    }
    document.body.append(d)
    d.showModal()
  })
}

/** 네 → true, 아니요·뒤로(Esc) → false */
export const ask = (message) => open(message, false)
/** 한 줄 입력. 그만두기 → null */
export const askText = (message) => open(message, true)
