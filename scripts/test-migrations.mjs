import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFile, readdir } from 'node:fs/promises';
import { PGlite } from '@electric-sql/pglite';

async function stubStorage(db) {
  // Storage REST itself is separate. Mock only its schema and current route setting.
  await db.exec(`create schema storage;
    create table storage.buckets(id text primary key,name text,public boolean,file_size_limit bigint,allowed_mime_types text[]);
    create table storage.objects(bucket_id text,name text,owner_id text,metadata jsonb,primary key(bucket_id,name));
    alter table storage.objects enable row level security;
    grant usage on schema storage to anon,authenticated;
    grant select, insert, update, delete on storage.objects to anon,authenticated;
    create function storage.allow_only_operation(op text) returns boolean language sql stable
      as $$ select op=current_setting('storage.operation',true) $$;
    create function storage.allow_any_operation(ops text[]) returns boolean language sql stable
      as $$ select current_setting('storage.operation',true)=any(ops) $$;`);
}

// Runs actual PostgreSQL policies/RPCs locally; does not claim hosted Auth/API coverage.
test('migration enforces owner isolation, grants, payload limits and stale-write rejection', async () => {
  const db = new PGlite();
  try {
    await db.exec(`create role anon; create role authenticated; create role service_role;
      create schema auth; create table auth.users(id uuid primary key);
      create table auth.sessions(id uuid primary key,user_id uuid not null references auth.users,not_after timestamptz);
      create function auth.uid() returns uuid language sql stable as
      $$ select nullif(current_setting('request.jwt.claim.sub',true),'')::uuid $$;
      grant usage on schema auth,public to anon,authenticated,service_role;
      grant execute on function auth.uid() to anon,authenticated;`);
    await stubStorage(db);
    for (const file of (await readdir(new URL('../supabase/migrations/', import.meta.url))).sort()) {
      if (file.endsWith('.sql')) await db.exec(await readFile(new URL('../supabase/migrations/'+file,import.meta.url),'utf8'));
    }
    const a='11111111-1111-4111-8111-111111111111', b='22222222-2222-4222-8222-222222222222';
    await db.query('insert into auth.users values ($1),($2)',[a,b]);
    const snapshot={schemaVersion:1,profile:{displayName:'Student',studyGroup:''},subjects:[],tasks:[],lessons:[],notes:[]};
    const asUser=async uid=>{ await db.exec('reset role; set role authenticated'); await db.query("select set_config('request.jwt.claim.sub',$1,false)",[uid]); };
    const save=async (revision,data=snapshot)=>(await db.query('select public.save_uniplan_state($1,$2::jsonb) as result',[revision,JSON.stringify(data)])).rows[0].result;
    await asUser(a);
    assert.deepEqual(await save(0),{ok:true,revision:1});
    assert.deepEqual(await save(0),{ok:false,conflict:true,revision:1});
    assert.deepEqual(await save(1),{ok:true,revision:2});
    assert.deepEqual(await save(1),{ok:false,conflict:true,revision:2});
    await assert.rejects(()=>save(-1));
    await assert.rejects(()=>save(2,{}));
    await assert.rejects(()=>save(2,{...snapshot,schemaVersion:'1'}));
    await assert.rejects(()=>save(2,{...snapshot,notes:['x'.repeat(2100000)]}));
    await assert.rejects(()=>db.query('update public.uniplan_state set user_id=$1',[b]));
    await asUser(b);
    assert.equal((await db.query('select * from public.uniplan_state')).rows.length,0);
    assert.equal((await db.query('update public.uniplan_state set revision=99 returning *')).rows.length,0);
    await assert.rejects(()=>db.query('insert into public.uniplan_state(user_id,payload) values ($1,$2)',[a,JSON.stringify(snapshot)]));
    await assert.rejects(()=>db.query('insert into public.uniplan_state(user_id,payload) values ($1,$2)',[b,'{}']));
    assert.deepEqual(await save(0),{ok:true,revision:1});
    await asUser(a);
    assert.equal((await db.query('select revision from public.uniplan_state')).rows[0].revision,2);
    await db.exec('reset role; set role anon');
    await assert.rejects(()=>db.query('select * from public.uniplan_state'));
    await assert.rejects(()=>save(0));
    await asUser('');
    assert.equal((await db.query('select * from public.uniplan_state')).rows.length,0);
    await assert.rejects(()=>save(0));
  } finally { await db.close(); }
});

test('chat private directory, stable direct IDs and group membership are enforced in PostgreSQL', async () => {
  const db=new PGlite();
  const a='11111111-1111-4111-8111-111111111111', b='22222222-2222-4222-8222-222222222222', c='33333333-3333-4333-8333-333333333333';
  try {
    await db.exec(`create role anon; create role authenticated; create role service_role;
      create schema auth; create table auth.users(id uuid primary key);
      create table auth.sessions(id uuid primary key,user_id uuid not null references auth.users,not_after timestamptz);
      create function auth.uid() returns uuid language sql stable as
      $$ select nullif(current_setting('request.jwt.claim.sub',true),'')::uuid $$;
      grant usage on schema auth,public to anon,authenticated,service_role;`);
    await stubStorage(db);
    for(const file of (await readdir(new URL('../supabase/migrations/', import.meta.url))).sort()) {
      if(file.endsWith('.sql')) await db.exec(await readFile(new URL('../supabase/migrations/'+file,import.meta.url),'utf8'));
    }
    await db.query('insert into auth.users values ($1),($2),($3)',[a,b,c]);
    const as=async(uid,role='authenticated')=>{
      await db.exec('reset role; set role '+role);
      await db.query("select set_config('request.jwt.claim.sub',$1,false)",[uid]);
    };
    const chat=async(op,input={})=>(await db.query('select public.uniplan_chat($1,$2::jsonb) as result',[op,JSON.stringify(input)])).rows[0].result;
    await as('', 'anon');
    await assert.rejects(()=>chat('search',{query:'Alice'}),/permission denied/);
    await as('');
    await assert.rejects(()=>chat('list'),/Authentication required/);
    await as(a);
    assert.deepEqual(await chat('list'),{ok:true,profile:null,rooms:[]});
    await assert.rejects(()=>chat('group',{name:'Сабақ',listed:false}),/Create a chat profile first/);
    assert.deepEqual(await chat('profile',{name:'Alice',listed:true,studyGroup:'IS-321'}),{ok:true});
    const aid=(await chat('list')).profile.id;
    assert.notEqual(aid,a);
    assert.deepEqual(await chat('search',{query:'Alice'}),{ok:true,results:[]});
    await assert.rejects(()=>db.query('select * from uniplan_chat_private.profiles'),/permission denied/);
    await as(b);
    await chat('profile',{name:'Bob',listed:false});
    const bid=(await chat('list')).profile.id;
    assert.deepEqual(await chat('search',{query:'ALICE'}),{ok:true,results:[{id:aid,name:'Alice',type:'person',studyGroup:'IS-321'}]});
    assert.deepEqual(await chat('search',{query:aid}),{ok:true,results:[{id:aid,name:'Alice',type:'person',studyGroup:'IS-321'}]});
    assert.equal((await chat('search',{query:'is-321'})).results[0].id,aid);
    assert.deepEqual(await chat('search',{query:a}),{ok:true,results:[]});
    await as(a);
    assert.deepEqual((await chat('search',{query:bid})).results,[]);
    await assert.rejects(()=>chat('direct',{id:bid}),/Contact unavailable/);
    const privateGroup=(await chat('group',{name:'Private study',listed:false})).id;
    const publicGroup=(await chat('group',{name:'Public study',listed:true})).id;
    await chat('send',{id:privateGroup,text:'Group pre-invite',sender_uid:c});
    await as(b);
    const dm=(await chat('direct',{id:aid})).id;
    assert.equal((await chat('direct',{id:aid})).id,dm);
    await chat('send',{id:dm,text:'From Bob'});
    assert.deepEqual((await chat('search',{query:'study'})).results,[{id:publicGroup,name:'Public study',type:'group',studyGroup:''}]);
    await assert.rejects(()=>chat('join',{id:privateGroup}),/unavailable/);
    await as(c);
    await chat('profile',{name:'Carol',listed:true});
    await assert.rejects(()=>chat('messages',{id:dm}),/unavailable/);
    await assert.rejects(()=>chat('send',{id:dm,text:'spoof'}),/unavailable/);
    const cid=(await chat('list')).profile.id;
    await as(a);
    assert.equal((await chat('messages',{id:dm})).messages[0].sender,'Bob');
    await chat('invite',{id:privateGroup,person:cid});
    await chat('send',{id:privateGroup,text:'Visible after joining'});
    await as(c);
    assert.deepEqual((await chat('messages',{id:privateGroup})).messages.map(x=>x.text),['Visible after joining']);
    await assert.rejects(()=>chat('invite',{id:privateGroup,person:bid}),/owner/);
    await chat('join',{id:publicGroup});
    await chat('send',{id:publicGroup,text:'Visible to members'});
    await as(a);
    assert.deepEqual((await chat('room',{id:publicGroup})).members,[{id:cid,name:'Carol'}]);
    await db.exec('reset role');
    await db.query(`insert into uniplan_chat_private.messages(room_id,sender_uid,body)
      select $1,$2, 'page '||n from generate_series(1,41) as n`,[publicGroup,a]);
    await as(a);
    const latest=(await chat('messages',{id:publicGroup})).messages;
    assert.equal(latest.length,40);
    assert.equal(latest[0].text,'page 2');
    assert.deepEqual((await chat('messages',{id:publicGroup,before:latest[0].sequence})).messages.map(x=>x.text),
      ['Visible to members','page 1']);
    await chat('remove',{id:publicGroup,person:cid});
    await as(c);
    await assert.rejects(()=>chat('messages',{id:publicGroup}),/unavailable/);
    await assert.rejects(()=>chat('join',{id:publicGroup}),/unavailable/);
    await chat('leave',{id:privateGroup});
    await assert.rejects(()=>chat('messages',{id:privateGroup}),/unavailable/);
    await as(a);
    await chat('profile',{name:'Alice',listed:false});
    await as(b);
    assert.deepEqual((await chat('search',{query:aid})).results,[]);
    assert.equal((await chat('messages',{id:dm})).messages[0].mine,true);
    await assert.rejects(()=>chat('send',{id:dm,text:'x'.repeat(2001)}),/Invalid message/);
    const photo = async (op, room=null, image=null) => (await db.query(
      'select public.uniplan_chat_photo($1,$2,$3) result',[op,room,image])).rows[0].result;
    // Synthetic JPEG marker bytes: Android independently checks encoding/dimensions.
    const jpeg = Buffer.from([255,216,1,2,3,255,217]).toString('base64');
    assert.deepEqual(await photo('peer',dm),{ok:true,image:null});
    await assert.rejects(()=>photo('set',dm,jpeg),/Invalid photo request/);
    await as(a);
    await assert.rejects(()=>photo('set',null,'AAAAAA=='),/Invalid avatar/);
    await assert.rejects(()=>photo('set',null,'A'.repeat(32772)),/Invalid avatar/);
    assert.deepEqual(await photo('set',null,jpeg),{ok:true});
    assert.deepEqual(await photo('self'),{ok:true,image:jpeg});
    await assert.rejects(()=>db.query('select * from uniplan_chat_private.avatars'),/permission denied/);
    await as(b);
    assert.deepEqual(await photo('self'),{ok:true,image:null});
    assert.deepEqual(await photo('peer',dm),{ok:true,image:null});
    await db.exec('reset role');
    await db.query('insert into uniplan_chat_private.messages(room_id,sender_uid,body) values ($1,$2,$3)',
      [dm,a,'I choose to join this conversation']);
    await as(b);
    assert.deepEqual(await photo('peer',dm),{ok:true,image:jpeg});
    await as(c);
    assert.deepEqual(await photo('peer',dm),{ok:true,image:null});
    assert.deepEqual(await photo('peer',publicGroup),{ok:true,image:null});
    await as('', 'anon');
    await assert.rejects(()=>photo('self'),/permission denied/);
    await as(a);
    assert.deepEqual(await photo('set'),{ok:true});
    await as(b);
    assert.deepEqual(await photo('peer',dm),{ok:true,image:null});

  } finally { await db.close(); }
});

test('push queue excludes senders and outsiders, rechecks permissions and binds tokens to active sessions', async () => {
  const db = new PGlite();
  const a='11111111-1111-4111-8111-111111111111', b='22222222-2222-4222-8222-222222222222', c='33333333-3333-4333-8333-333333333333';
  const sa='aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa', sb='bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb', sc='cccccccc-cccc-4ccc-8ccc-cccccccccccc';
  const install='dddddddd-dddd-4ddd-8ddd-dddddddddddd';
  const tokenFor = uid => 'synthetic-fcm-token-' + uid;
  try {
    await db.exec(`create role anon; create role authenticated; create role service_role;
      create schema auth; create table auth.users(id uuid primary key);
      create table auth.sessions(id uuid primary key,user_id uuid not null references auth.users,not_after timestamptz);
      create function auth.uid() returns uuid language sql stable as
      $$ select nullif(current_setting('request.jwt.claim.sub',true),'')::uuid $$;
      grant usage on schema auth,public to anon,authenticated,service_role;
      grant execute on function auth.uid() to anon,authenticated;`);
    await stubStorage(db);
    for (const file of (await readdir(new URL('../supabase/migrations/', import.meta.url))).sort()) {
      if (file.endsWith('.sql')) await db.exec(await readFile(new URL('../supabase/migrations/'+file,import.meta.url),'utf8'));
    }
    await db.query('insert into auth.users values ($1),($2),($3)',[a,b,c]);
    await db.query('insert into auth.sessions values ($1,$2,null),($3,$4,null),($5,$6,null)',[sa,a,sb,b,sc,c]);
    const role = async (r) => {
      await db.exec('reset role;' + (r ? ' set role '+r : ''));
    };
    const user = async (uid, session, anonymous=false) => {
      await role('authenticated');
      await db.query("select set_config('request.jwt.claim.sub',$1,false), set_config('request.jwt.claims',$2,false)",
        [uid,JSON.stringify({sub:uid,session_id:session,is_anonymous:anonymous})]);
    };
    const chat = async (op,input={}) => (await db.query('select public.uniplan_chat($1,$2::jsonb) result',
      [op,JSON.stringify(input)])).rows[0].result;
    const register = async (uid) => (await chat('push_register',{installationId:install,token:tokenFor(uid)})).endpointId;
    const claim = async () => (await db.query('select * from public.uniplan_push_claim()')).rows;
    const payload = async j => (await db.query('select * from public.uniplan_push_payload($1,$2)',[j.id,j.lease_id])).rows;
    const settle = async (j,result,seconds=0) => db.query('select public.uniplan_push_settle($1,$2,$3,$4)',
      [j.id,j.lease_id,result,seconds]);
    await role('anon');
    await assert.rejects(()=>claim(),{code:'42501'});
    await assert.rejects(()=>register(a),{code:'42501'});
    await user(a,sb);
    await assert.rejects(()=>register(a),{code:'42501'});
    await user(a,sa,true);
    await assert.rejects(()=>register(a),{code:'42501'});
    await user(a,sa);
    await assert.rejects(()=>claim(),{code:'42501'});
    await assert.rejects(()=>db.query('select * from uniplan_chat_private.push_devices'),{code:'42501'});
    await assert.rejects(()=>chat('push_register',{installationId:install,token:'invalid'}),{code:'22023'});
    const endpointA = await register(a);
    assert.equal(await register(a),endpointA);
    await chat('profile',{name:'Sender',listed:true});
    const room=(await chat('group',{name:'Members only',listed:true})).id;
    await user(b,sb);
    const endpointB = await register(b);
    await chat('profile',{name:'Member',listed:true});
    const publicB = (await chat('list')).profile.id;
    await chat('join',{id:room});
    await user(c,sc);
    await register(c);
    await chat('profile',{name:'Outsider',listed:true});
    await user(a,sa);
    await chat('send',{id:room,text:'private content'});
    await role('service_role');
    await assert.rejects(()=>db.query('select * from uniplan_chat_private.push_devices'),{code:'42501'});
    const [first] = await claim();
    assert.ok(first);
    assert.deepEqual(await claim(),[]); // lease blocks concurrent claim
    assert.deepEqual(await payload(first),[{token:tokenFor(b),endpoint_id:endpointB}]);
    assert.deepEqual(await payload({...first,lease_id:sb}),[]);
    await settle(first,'retry',180);
    assert.deepEqual(await payload(first),[]);
    assert.deepEqual(await claim(),[]);
    await role();
    const delayed=(await db.query('select available_at-current_timestamp > interval \'2 minutes\' as delayed from uniplan_chat_private.push_outbox')).rows[0];
    assert.equal(delayed.delayed,true);
    await db.query('update uniplan_chat_private.push_outbox set available_at=now() where id=$1',[first.id]);
    await role('service_role');
    const [second]=await claim();
    assert.equal(second.id,first.id);
    assert.notEqual(second.lease_id,first.lease_id);
    await settle(first,'sent'); // a stale worker cannot delete a newer lease
    assert.deepEqual(await payload(second),[{token:tokenFor(b),endpoint_id:endpointB}]);
    await user(a,sa);
    await chat('remove',{id:room,person:publicB});
    await chat('invite',{id:room,person:publicB});
    await role('service_role');
    assert.deepEqual(await payload(second),[]); // rejoining cannot see earlier messages
    await settle(second,'cancel');
    await user(a,sa);
    await chat('send',{id:room,text:'new message'});
    await role('service_role');
    const [oldJob]=await claim();
    await user(b,sb);
    const endpointNew = (await chat('push_register',{installationId:install,token:tokenFor(b)+'-rotated'})).endpointId;
    assert.notEqual(endpointNew,endpointB);
    await role('service_role');
    assert.deepEqual(await payload(oldJob),[]);
    await settle(oldJob,'unregistered'); // cannot revoke the refreshed endpoint
    await user(a,sa);
    await chat('send',{id:room,text:'message before token revoked'});
    await role('service_role');
    const [newJob]=await claim();
    assert.equal((await payload(newJob))[0].endpoint_id,endpointNew);
    await settle(newJob,'unregistered');
    await user(a,sa);
    await chat('send',{id:room,text:'no active endpoint'});
    await role('service_role');
    assert.deepEqual(await claim(),[]);
    await user(b,sb);
    const registeredAgain=await register(b);
    assert.notEqual(registeredAgain,endpointNew);
    await user(a,sa);
    await chat('send',{id:room,text:'message before session revoked'});
    await role('service_role');
    const [sessionJob]=await claim();
    await role();
    await db.query('delete from auth.sessions where id=$1',[sb]);
    await role('service_role');
    assert.deepEqual(await payload(sessionJob),[]);
    await user(b,sb);
    await assert.rejects(()=>register(b),{code:'42501'});
    await user(a,sa);
    assert.deepEqual(await chat('push_unregister',{installationId:install}),{ok:true});
  } finally { await db.close(); }
});

test('chat attachments enforce room and history access, safe payloads, and private immutable files', async () => {
  const db=new PGlite();
  const a='11111111-1111-4111-8111-111111111111';
  const b='22222222-2222-4222-8222-222222222222';
  const c='33333333-3333-4333-8333-333333333333';
  const schedule=[{day:1,number:2,start:565,end:615,subject:'3D Max',type:'Дәріс',teacher:'',room:'314'}];
  const exams=[{start:1797307200,title:'3D Max-та моделдеу',room:'315'}];
  const bucket='uniplan-chat-attachments';
  try {
    await db.exec(`create role anon; create role authenticated; create role service_role;
      create schema auth; create table auth.users(id uuid primary key);
      create table auth.sessions(id uuid primary key,user_id uuid not null references auth.users,not_after timestamptz);
      create function auth.uid() returns uuid language sql stable as
        $$ select nullif(current_setting('request.jwt.claim.sub',true),'')::uuid $$;
      grant usage on schema auth,public to anon,authenticated,service_role;`);
    await stubStorage(db);
    for (const file of (await readdir(new URL('../supabase/migrations/',import.meta.url))).sort()) {
      if (file.endsWith('.sql')) await db.exec(await readFile(new URL('../supabase/migrations/'+file,import.meta.url),'utf8'));
    }
    await db.query('insert into auth.users values ($1),($2),($3)',[a,b,c]);
    assert.deepEqual((await db.query('select public,file_size_limit::int as bytes from storage.buckets where id=$1',[bucket])).rows,
      [{public:false,bytes:20971520}]);
    const as=async (uid,role='authenticated')=>{
      await db.exec('reset role; set role '+role);
      await db.query("select set_config('request.jwt.claim.sub',$1,false)",[uid]);
    };
    const rpc=async (name,op,input={})=>(await db.query('select public.'+name+'($1,$2::jsonb) as result',
      [op,JSON.stringify(input)])).rows[0].result;
    const chat=(op,input)=>rpc('uniplan_chat',op,input);
    const share=(op,input)=>rpc('uniplan_chat_share',op,input);
    const storageOp=op=>db.query("select set_config('storage.operation',$1,false)",[op]);
    const storageRead=async path=>(await db.query('select name from storage.objects where bucket_id=$1 and name=$2',[bucket,path])).rows;
    const storageInsert=(path, owner, n, mime='application/octet-stream')=>
      db.query('insert into storage.objects values ($1,$2,$3,$4::jsonb)',[bucket,path,owner,JSON.stringify({size:n,mimetype:mime})]);

    await as(a); await chat('profile',{name:'A',listed:true});
    await as(b); await chat('profile',{name:'B',listed:true});
    const bId=(await chat('list')).profile.id;
    await as(c); await chat('profile',{name:'C',listed:true});
    const cId=(await chat('list')).profile.id;
    await as(a);
    const id=(await chat('group',{name:'Study',listed:false})).id;
    await chat('invite',{id,person:bId});
    await chat('send',{id,text:'regular text'});
    await assert.rejects(()=>share('send_data',{id,kind:'schedule',rows:[{...schedule[0],password:'do-not-share'}]}),/Invalid shared data/);
    await assert.rejects(()=>share('send_data',{id,kind:'schedule',rows:[{...schedule[0],day:0}]}),/Invalid shared data/);
    await assert.rejects(()=>share('send_data',{id,kind:'exams',rows:[{...exams[0],start:"1797307200"}]}),/Invalid shared data/);
    await assert.rejects(()=>share('send_data',{id,kind:'exams',rows:[]}),/Invalid shared data/);
    await share('send_data',{id,kind:'schedule',rows:schedule});
    await share('send_data',{id,kind:'exams',rows:exams});
    await assert.rejects(()=>share('reserve_file',{id,name:'../private.png',size:4}),/Invalid file/);
    await assert.rejects(()=>share('reserve_file',{id,name:'too large.zip',size:20971521}),/File size limit/);
    const {path}=await share('reserve_file',{id,name:'график.pdf',size:4});
    assert.equal(path.split('/')[0],id);
    assert.ok(!path.includes(a));
    await assert.rejects(()=>share('send_file',{id,path}),/Upload incomplete/);

    await as(b); await storageOp('storage.object.upload');
    await assert.rejects(()=>storageInsert(path,b,4),/row-level security/);
    await assert.rejects(()=>share('send_file',{id,path}),/Attachment unavailable/);
    await as(a); await storageOp('storage.object.upload');
    await storageInsert(path,a,4);
    await storageOp('storage.object.get_authenticated');
    assert.deepEqual(await storageRead(path),[]);
    assert.deepEqual(await share('send_file',{id,path}),{ok:true});
    assert.deepEqual(await share('send_file',{id,path}),{ok:true}); // network retry is idempotent
    await storageOp('storage.object.delete');
    assert.equal((await db.query('delete from storage.objects where name=$1',[path])).affectedRows,0);
    await share('cancel_file',{id,path});
    await chat('invite',{id,person:cId});

    await as(b);
    const {messages}=await share('messages',{id});
    assert.equal(messages.length,4);
    assert.equal(messages[0].attachment,undefined);
    assert.deepEqual(messages[1].attachment,{kind:'schedule'});
    assert.deepEqual(messages[2].attachment,{kind:'exams'});
    assert.deepEqual(messages[3].attachment,{kind:'file',name:'график.pdf',size:4,path});
    assert.equal((await chat('messages',{id})).messages[3].attachment,undefined);
    assert.deepEqual(await share('get_data',{id,sequence:messages[1].sequence}),{ok:true,kind:'schedule',rows:schedule});
    assert.deepEqual(await share('get_data',{id,sequence:messages[2].sequence}),{ok:true,kind:'exams',rows:exams});
    await assert.rejects(()=>share('get_data',{id,sequence:messages[3].sequence}),/Attachment unavailable/);
    assert.equal((await share('messages',{id,before:messages[3].sequence})).messages.length,3);
    for (const op of ['storage.object.sign','storage.object.sign_many','storage.object.list','storage.object.upload_update']) {
      await storageOp(op); assert.deepEqual(await storageRead(path),[]);
    }
    await storageOp('storage.object.get_authenticated');
    assert.deepEqual(await storageRead(path),[{name:path}]);
    await as(c);
    assert.deepEqual((await share('messages',{id})).messages,[]);
    await assert.rejects(()=>share('get_data',{id,sequence:messages[1].sequence}),/Attachment unavailable/);
    assert.deepEqual(await storageRead(path),[]);
    await as(a); await chat('remove',{id,person:bId});
    await as(b);
    await assert.rejects(()=>share('messages',{id}),/Conversation unavailable/);
    assert.deepEqual(await storageRead(path),[]);

    await as(a);
    const draft=(await share('reserve_file',{id,name:'draft.bin',size:2})).path;
    await storageOp('storage.object.upload'); await storageInsert(draft,a,3);
    await assert.rejects(()=>share('send_file',{id,path:draft}),/Upload incomplete/);
    await storageOp('storage.object.delete');
    assert.equal((await db.query('delete from storage.objects where name=$1',[draft])).affectedRows,1);
    await share('cancel_file',{id,path:draft});
    await storageOp('storage.object.upload');
    await assert.rejects(()=>storageInsert(draft,a,2),/row-level security/);

    await as('', 'anon'); await storageOp('storage.object.get_authenticated');
    await assert.rejects(()=>share('messages',{id}),/permission denied/);
    assert.deepEqual(await storageRead(path),[]);
  } finally { await db.close(); }
});

test('exam snapshots merge through a versioned owner-only endpoint', async () => {
  const db = new PGlite();
  try {
    await db.exec(`create role anon; create role authenticated;
      create schema auth; create table auth.users(id uuid primary key);
      create function auth.uid() returns uuid language sql stable as
      $$ select nullif(current_setting('request.jwt.claim.sub',true),'')::uuid $$;
      grant usage on schema auth,public to anon,authenticated;`);
    const migrations = new URL('../supabase/migrations/', import.meta.url);
    const file = (await readdir(migrations)).find(x => x.endsWith('_uniplan_exam_state.sql'));
    await db.exec(await readFile(new URL(file,migrations),'utf8'));
    const a='11111111-1111-4111-8111-111111111111', b='22222222-2222-4222-8222-222222222222';
    await db.query('insert into auth.users values ($1),($2)',[a,b]);
    const as = async (id, role = 'authenticated') => {
      await db.exec('reset role; set role '+role);
      await db.query("select set_config('request.jwt.claim.sub',$1,false)", [id]);
    };
    const get = async () => (await db.query('select revision, exams from public.uniplan_exam_state')).rows;
    const save = async (rev, exams) => (await db.query('select public.save_uniplan_exams($1,$2::jsonb) as result',
      [rev,JSON.stringify(exams)])).rows[0].result;
    const fixture = [{start:1797307200,title:'Пән',room:'315'}];
    await as('', 'anon');
    await assert.rejects(get);
    await assert.rejects(() => save(0,fixture));
    await as(a);
    for (const invalid of [{}, [false], [{title:'X',room:''}], [{...fixture[0],title:3}],
      Array.from({length:201}, () => fixture[0])]) {
      await assert.rejects(() => save(0,invalid));
    }
    assert.deepEqual(await save(0,fixture), {ok:true,revision:1});
    assert.deepEqual(await save(0,[]), {ok:false,conflict:true});
    assert.deepEqual((await get())[0].exams,fixture);
    await as(b);
    assert.deepEqual(await get(),[]);
    assert.deepEqual((await db.query('update public.uniplan_exam_state set exams=$1 returning user_id',['[]'])).rows,[]);
    await assert.rejects(() => db.query("insert into public.uniplan_exam_state values($1,1,'[]')",[a]));
    await as(a);
    assert.deepEqual(await save(1,[]),{ok:true,revision:2});
    assert.deepEqual((await get())[0].exams,[]);
  } finally { await db.close(); }
});
