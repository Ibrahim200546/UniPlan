import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFile, readdir } from 'node:fs/promises';
import { PGlite } from '@electric-sql/pglite';

// Runs actual PostgreSQL policies/RPCs locally; does not claim hosted Auth/API coverage.
test('migration enforces owner isolation, grants, payload limits and stale-write rejection', async () => {
  const db = new PGlite();
  try {
    await db.exec(`create role anon; create role authenticated;
      create schema auth; create table auth.users(id uuid primary key);
      create function auth.uid() returns uuid language sql stable as
      $$ select nullif(current_setting('request.jwt.claim.sub',true),'')::uuid $$;
      grant usage on schema auth,public to anon,authenticated;
      grant execute on function auth.uid() to anon,authenticated;`);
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
    await db.exec(`create role anon; create role authenticated;
      create schema auth; create table auth.users(id uuid primary key);
      create function auth.uid() returns uuid language sql stable as
      $$ select nullif(current_setting('request.jwt.claim.sub',true),'')::uuid $$;
      grant usage on schema auth,public to anon,authenticated;`);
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
  } finally { await db.close(); }
});
