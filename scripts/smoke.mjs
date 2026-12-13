import { spawn } from 'node:child_process'
import { createInterface } from 'node:readline'
import assert from 'node:assert/strict'

const child = spawn('java', ['-jar', 'target/postgres-mcp-server.jar'], {stdio:['pipe','pipe','inherit']})
const lines = createInterface({input: child.stdout})[Symbol.asyncIterator]()
const timer = setTimeout(() => child.kill(), 45000)
let id = 0

function send(message) {
  child.stdin.write(JSON.stringify({jsonrpc:'2.0', ...message}) + '\n')
}

async function request(method, params = {}) {
  send({method, params, id: ++id})
  for (;;) {
    const {value, done} = await lines.next()
    assert(!done, 'Server exited before responding')
    const message = JSON.parse(value)
    if (message.id !== id) continue
    assert(!message.error, JSON.stringify(message.error))
    return message.result
  }
}

async function call(name, args = {}) {
  const reply = await request('tools/call', {name, arguments: args})
  assert(!reply.isError, name + ' failed')
  return reply.content[0].text
}

try {
  const ready = await request('initialize', {protocolVersion:'2025-11-25', capabilities:{},
    clientInfo:{name:'catalog-smoke',version:'1.0'}})
  assert(ready.capabilities.tools)
  send({method:'notifications/initialized'})
  const {tools} = await request('tools/list')
  assert.deepEqual(tools.map(t => t.name).sort(),
    ['analyze_schema','describe_table','list_relations','list_reports','run_report'])
  assert(tools.every(t => t.annotations.readOnlyHint && !t.annotations.destructiveHint))
  assert.match(await call('list_reports'), /order_totals/)
  assert.match(await call('run_report',{name:'customers'}), /Invalid request/)
  assert.match(await call('describe_table',{table:'public.hidden'}), /Invalid request/)
  console.log('MCP negotiation, tool discovery and guard checks passed.')
  if (!process.argv.includes('--offline')) {
    const relations = await call('list_relations')
    assert.match(relations, /orders/)
    assert.doesNotMatch(relations, /hidden/)
    const doc = await call('describe_table',{table:'orders'})
    assert.match(doc, /customers\.id/)
    assert.match(doc, /PK/)
    assert.match(await call('analyze_schema'), /staging/)
    const report = JSON.parse(await call('run_report',{name:'order_totals'}))
    assert.deepEqual(report, {truncated:false, rows:[{order_count:2,total:42}]})
    assert.match(await call('run_report',{name:'orders'}), /Invalid request/)
    const large = JSON.parse(await call('run_report',{name:'numbers'}))
    assert.equal(large.rows.length,50)
    assert.equal(large.truncated,true)
    console.log('PostgreSQL metadata, report permissions and result limits passed.')
  }
} finally {
  clearTimeout(timer)
  child.stdin.end()
  child.kill()
}
