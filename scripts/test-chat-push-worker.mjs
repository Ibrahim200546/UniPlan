import { test } from 'node:test';
import assert from 'node:assert/strict';
import { webcrypto } from 'node:crypto';
import { classifyFCM, createHandler, makeDelivery } from '../supabase/functions/uniplan-chat-push/worker.mjs';

const job='11111111-1111-4111-8111-111111111111', lease='22222222-2222-4222-8222-222222222222', endpoint='33333333-3333-4333-8333-333333333333';
const secret='x'.repeat(32);
const now=Date.UTC(2026,11,4,12);
const makeRequest = (value, method='POST') => new Request('https://example.invalid', {
  method, headers: {Authorization:'Bearer '+value},
});
const unregistered={error:{details:[{'@type':'type.googleapis.com/google.firebase.fcm.v1.FcmError',errorCode:'UNREGISTERED'}]}};

test('FCM data-only payload and classified failures expose no chat data or account identity', () => {
  assert.deepEqual(makeDelivery('synthetic-fcm-token',endpoint,job),{message:{
    token:'synthetic-fcm-token',data:{type:'uniplan_chat',endpointId:endpoint,eventId:job},
    android:{priority:'HIGH',ttl:'300s'},
  }});
  assert.deepEqual(classifyFCM(404,unregistered,null,now),{result:'unregistered',seconds:0});
  assert.deepEqual(classifyFCM(404,{},null,now),{result:'retry',seconds:0});
  assert.deepEqual(classifyFCM(403,{},null,now),{result:'retry',seconds:0});
  assert.deepEqual(classifyFCM(400,{},null,now),{result:'cancel',seconds:0});
  assert.deepEqual(classifyFCM(429,{},'5',now),{result:'retry',seconds:60});
  assert.deepEqual(classifyFCM(503,{},new Date(now+120000).toUTCString(),now),{result:'retry',seconds:120});
});

test('worker authenticates its scheduler and aborts before claiming a job when unconfigured', async () => {
  let calls=0;
  const handler=createHandler(k=>k==='UNIPLAN_PUSH_CRON_SECRET'?secret:undefined,async()=>{calls++;},()=>now);
  assert.equal((await handler(makeRequest('wrong'))).status,401);
  assert.equal((await handler(makeRequest(secret,'GET'))).status,405);
  assert.equal((await handler(makeRequest(secret))).status,503);
  assert.equal(calls,0);
});

test('authorized worker tests OAuth/safe FCM envelope and settles inaccessible jobs before any FCM call', async () => {
  const keys=await webcrypto.subtle.generateKey({name:'RSASSA-PKCS1-v1_5',modulusLength:2048,
    publicExponent:new Uint8Array([1,0,1]),hash:'SHA-256'},true,['sign','verify']);
  const pem=Buffer.from(await webcrypto.subtle.exportKey('pkcs8',keys.privateKey)).toString('base64');
  const account={type:'service_account',project_id:'uniplan-test',client_email:'worker@uniplan-test.iam.gserviceaccount.com',
    private_key:`-----BEGIN PRIVATE KEY-----\n${pem}\n-----END PRIVATE KEY-----`};
  const env={UNIPLAN_PUSH_CRON_SECRET:secret,FCM_SERVICE_ACCOUNT_JSON:JSON.stringify(account),
    SUPABASE_URL:'https://db.example.invalid',SUPABASE_SERVICE_ROLE_KEY:'mock-worker-key'};
  let allowed=false, fcmCalls=0, oauth=0;
  const settled=[];
  const handler=createHandler(k=>env[k],async (url,init)=>{
    if (url==='https://oauth2.googleapis.com/token') {
      oauth++;
      const [head,claims,sig]=init.body.get('assertion').split('.');
      assert.equal(JSON.parse(Buffer.from(claims,'base64url')).scope,'https://www.googleapis.com/auth/firebase.messaging');
      assert.equal(await webcrypto.subtle.verify('RSASSA-PKCS1-v1_5',keys.publicKey,Buffer.from(sig,'base64url'),
        new TextEncoder().encode(head+'.'+claims)),true);
      return Response.json({access_token:'mock-fcm-bearer',expires_in:3600});
    }
    if (url.startsWith(env.SUPABASE_URL)) {
      assert.equal(init.headers.apikey,'mock-worker-key');
      assert.equal(init.headers.Authorization,'Bearer mock-worker-key');
      if (url.endsWith('_claim')) return Response.json([{id:job,lease_id:lease}]);
      if (url.endsWith('_payload')) return Response.json(allowed ? [{token:'synthetic-token',endpoint_id:endpoint}] : []);
      settled.push(JSON.parse(init.body));
      return new Response(null,{status:204});
    }
    assert.equal(url,'https://fcm.googleapis.com/v1/projects/uniplan-test/messages:send');
    assert.equal(init.headers.Authorization,'Bearer mock-fcm-bearer');
    assert.deepEqual(JSON.parse(init.body),makeDelivery('synthetic-token',endpoint,job));
    fcmCalls++;
    return Response.json(unregistered,{status:404});
  },()=>now);
  assert.equal((await handler(makeRequest(secret))).status,200);
  assert.equal(fcmCalls,0);
  assert.equal(settled[0].result,'cancel');
  allowed=true;
  const resp=await handler(makeRequest(secret));
  assert.equal(resp.status,200);
  assert.deepEqual(await resp.json(),{ok:true,sent:0,cancelled:1,retries:0,workerErrors:0});
  assert.equal(oauth,1);
  assert.equal(fcmCalls,1);
  assert.deepEqual(settled[1],{job,lease,result:'unregistered',retry_seconds:0});
});
