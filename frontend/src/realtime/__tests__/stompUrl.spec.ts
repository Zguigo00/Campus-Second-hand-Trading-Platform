import { describe, expect, it } from 'vitest'
import { buildStompBrokerUrl } from '../stompClient'

describe('buildStompBrokerUrl', () => {
  it('converts https API base URL to wss /ws without query params', () => {
    const url = buildStompBrokerUrl('https://api.campus.example.com', 'https://campus.example.com')
    expect(url).toBe('wss://api.campus.example.com/ws')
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
    expect(buildStompBrokerUrl('', 'https://campus.example.com')).toBe('wss://campus.example.com/ws')
  })
})
