import { describe, expect, it } from 'vitest'
import { buildStompBrokerUrl } from '../stompClient'

describe('buildStompBrokerUrl', () => {
  it('converts https API base URL to wss /ws without query params', () => {
    const url = buildStompBrokerUrl('https://campus-api.zguigo.shop', 'https://campus.zguigo.shop')
    expect(url).toBe('wss://campus-api.zguigo.shop/ws')
    expect(url).not.toContain('?')
    expect(url).not.toContain('token')
  })

  it('strips trailing slash and converts http API base URL to ws /ws', () => {
    expect(buildStompBrokerUrl('http://localhost:8080/', 'http://localhost:5173')).toBe(
      'ws://localhost:8080/ws'
    )
  })

  it('falls back to current window origin when API base URL is blank', () => {
    expect(buildStompBrokerUrl('', 'http://localhost:5173')).toBe('ws://localhost:5173/ws')
    expect(buildStompBrokerUrl('', 'https://campus.zguigo.shop')).toBe('wss://campus.zguigo.shop/ws')
  })
})
