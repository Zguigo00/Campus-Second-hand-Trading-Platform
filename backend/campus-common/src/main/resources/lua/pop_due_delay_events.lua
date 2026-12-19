-- Atomically pop up to ARGV[2] due members (score <= ARGV[1]) from Redis ZSet KEYS[1]
local members = redis.call('ZRANGEBYSCORE', KEYS[1], '-inf', ARGV[1], 'LIMIT', 0, tonumber(ARGV[2]))
if #members > 0 then
    redis.call('ZREM', KEYS[1], unpack(members))
end
return members
