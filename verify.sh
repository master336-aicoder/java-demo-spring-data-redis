#!/usr/bin/env bash
# Spring Data Redis HTTP 冒烟验证脚本（应用需在 8084 端口运行）
BASE="http://127.0.0.1:8084/api/redis"

echo "===== 1. String + TTL ====="
curl -s "$BASE/string/set?key=k1&value=hello&ttl=60"; echo

echo "===== 2. 对象序列化（JSON + @class） ====="
curl -s "$BASE/string/object?id=1"; echo

echo "===== 3. Hash ====="
curl -s "$BASE/hash?key=u1"; echo

echo "===== 4. List FIFO ====="
curl -s "$BASE/list?key=q1"; echo

echo "===== 5. Set 交集 ====="
curl -s "$BASE/set?key=s1"; echo

echo "===== 6. ZSet 排行榜 ====="
curl -s "$BASE/zset?key=rank"; echo

echo "===== 7. Pipeline vs 逐条 ====="
curl -s "$BASE/pipeline-vs-naive?count=500"; echo

echo "===== 8. 事务 MULTI/EXEC ====="
curl -s "$BASE/transaction"; echo

echo "===== 9. Lua CAS ====="
curl -s "$BASE/lua?expected=old&newValue=new"; echo

echo "===== 10. 分布式锁生命周期 ====="
curl -s "$BASE/lock?key=order-1"; echo

echo "===== 11. 发布订阅（异步，稍后 /pub/received 查看） ====="
curl -s "$BASE/pub?message=hello-redis"; echo
sleep 1
curl -s "$BASE/pub/received"; echo

echo "===== 12. 缓存命中（连续查询 DB 只查 1 次） ====="
curl -s "$BASE/cache/reset" >/dev/null
curl -s "$BASE/cache/get?id=8"; echo
curl -s "$BASE/cache/get?id=8"; echo
curl -s "$BASE/cache/get?id=8"; echo

echo "===== 清理测试 key（只删 ssd: 前缀） ====="
curl -s "$BASE/string/set?key=x&value=x" >/dev/null
