\set ON_ERROR_STOP on
insert into public.profiles(id,display_name) values
 ('11111111-1111-4111-8111-111111111111','Host'),
 ('22222222-2222-4222-8222-222222222222','Friend'),
 ('33333333-3333-4333-8333-333333333333','Stranger');
insert into public.friendships(user_id,friend_id) values
 ('11111111-1111-4111-8111-111111111111','22222222-2222-4222-8222-222222222222'),
 ('22222222-2222-4222-8222-222222222222','11111111-1111-4111-8111-111111111111');

-- A password-protected room can be entered only by the friend addressed by its invite.
insert into public.rooms(id,name,host_id,visibility,status,max_players,password_hash)
values('aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa','Locked room',
 '11111111-1111-4111-8111-111111111111','public','waiting',4,'bcrypt-hash');
insert into public.room_members(room_id,user_id,seat_no) values
 ('aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa','11111111-1111-4111-8111-111111111111',1);
select set_config('request.jwt.claim.sub','11111111-1111-4111-8111-111111111111',false);
select public.send_room_invite('aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa','22222222-2222-4222-8222-222222222222') as invite_id \gset
select set_config('request.jwt.claim.sub','33333333-3333-4333-8333-333333333333',false);
do $$ begin
  begin
    perform * from public.join_room_with_invitation((select id from room_invites where receiver_id='22222222-2222-4222-8222-222222222222'));
    raise exception 'stranger unexpectedly accepted invite';
  exception when others then
    if sqlerrm = 'stranger unexpectedly accepted invite' then raise; end if;
  end;
end $$;

-- A room member cannot invite a non-friend.
select set_config('request.jwt.claim.sub','11111111-1111-4111-8111-111111111111',false);
do $test$ begin
  begin
    perform public.send_room_invite('aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa',
      '33333333-3333-4333-8333-333333333333');
    raise exception 'non-friend invitation unexpectedly sent';
  exception when others then
    if sqlerrm = 'non-friend invitation unexpectedly sent' then raise; end if;
  end;
end $test$;

-- A friend who is not a member of the room cannot send an invitation from it.
select set_config('request.jwt.claim.sub','22222222-2222-4222-8222-222222222222',false);
do $test$ begin
  begin
    perform public.send_room_invite('aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa',
      '11111111-1111-4111-8111-111111111111');
    raise exception 'non-member invitation unexpectedly sent';
  exception when others then
    if sqlerrm = 'non-member invitation unexpectedly sent' then raise; end if;
  end;
end $test$;

-- The invitation cannot be claimed by the host or another account.
select set_config('request.jwt.claim.sub','11111111-1111-4111-8111-111111111111',false);
do $test$ begin
  begin
    perform * from public.join_room_with_invitation((select id from room_invites where receiver_id='22222222-2222-4222-8222-222222222222'));
    raise exception 'wrong recipient unexpectedly accepted invite';
  exception when others then
    if sqlerrm = 'wrong recipient unexpectedly accepted invite' then raise; end if;
  end;
end $test$;

-- A valid invitation becomes unusable after the room starts.
update public.rooms set status='playing' where id='aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa';
select set_config('request.jwt.claim.sub','22222222-2222-4222-8222-222222222222',false);
do $test$ begin
  begin
    perform * from public.join_room_with_invitation((select id from room_invites where receiver_id='22222222-2222-4222-8222-222222222222'));
    raise exception 'invite unexpectedly joined a playing room';
  exception when others then
    if sqlerrm = 'invite unexpectedly joined a playing room' then raise; end if;
  end;
end $test$;
update public.rooms set status='waiting' where id='aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa';

-- A valid invitation cannot exceed the room capacity.
update public.rooms set max_players=2 where id='aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa';
insert into public.room_members(room_id,user_id,seat_no)
values('aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa','33333333-3333-4333-8333-333333333333',2);
do $test$ begin
  begin
    perform * from public.join_room_with_invitation((select id from room_invites where receiver_id='22222222-2222-4222-8222-222222222222'));
    raise exception 'invite unexpectedly exceeded room capacity';
  exception when others then
    if sqlerrm = 'invite unexpectedly exceeded room capacity' then raise; end if;
  end;
end $test$;
delete from public.room_members
where room_id='aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa'
  and user_id='33333333-3333-4333-8333-333333333333';
update public.rooms set max_players=4 where id='aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa';

select set_config('request.jwt.claim.sub','22222222-2222-4222-8222-222222222222',false);
do $$ declare joined record; begin
  select * into joined from public.join_room_with_invitation((select id from room_invites where receiver_id='22222222-2222-4222-8222-222222222222'));
  if joined.id <> 'aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa'::uuid then raise exception 'wrong room returned'; end if;
  if not joined.is_locked then raise exception 'password lock metadata lost'; end if;
  if joined.member_count <> 2 then raise exception 'invitee was not seated'; end if;
  if exists(select 1 from room_invites where receiver_id='22222222-2222-4222-8222-222222222222') then raise exception 'invite was not consumed'; end if;
end $$;

-- Expired invitations are rejected.
insert into public.room_invites(room_id,sender_id,receiver_id,expires_at)
values('aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa',
 '11111111-1111-4111-8111-111111111111',
 '33333333-3333-4333-8333-333333333333',now()-interval '1 minute');
select id as expired_invite_id from public.room_invites where receiver_id='33333333-3333-4333-8333-333333333333' \gset
select set_config('request.jwt.claim.sub','33333333-3333-4333-8333-333333333333',false);
do $$ begin
  begin
    perform * from public.join_room_with_invitation((select id from room_invites where receiver_id='33333333-3333-4333-8333-333333333333'));
    raise exception 'expired invitation unexpectedly accepted';
  exception when others then
    if sqlerrm = 'expired invitation unexpectedly accepted' then raise; end if;
  end;
end $$;

-- Last-member cleanup deletes the room; leaving the host transfers ownership.
insert into public.rooms(id,name,host_id,max_players)
values('bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb','Transfer room',
 '11111111-1111-4111-8111-111111111111',4);
insert into public.room_members(room_id,user_id,seat_no) values
 ('bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb','11111111-1111-4111-8111-111111111111',1),
 ('bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb','22222222-2222-4222-8222-222222222222',2);
select set_config('request.jwt.claim.sub','11111111-1111-4111-8111-111111111111',false);
select public.leave_room('bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb');
do $$ begin
  if (select host_id from rooms where id='bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb')
     <> '22222222-2222-4222-8222-222222222222'::uuid then
    raise exception 'host was not transferred to remaining member';
  end if;
end $$;
select set_config('request.jwt.claim.sub','22222222-2222-4222-8222-222222222222',false);
select public.leave_room('bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb');
do $$ begin
  if exists(select 1 from rooms where id='bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb') then
    raise exception 'empty room was not deleted';
  end if;
end $$;

-- A playing room cannot be left through leave_room.
insert into public.rooms(id,name,host_id,status)
values('cccccccc-cccc-4ccc-8ccc-cccccccccccc','Active room',
 '11111111-1111-4111-8111-111111111111','playing');
insert into public.room_members(room_id,user_id,seat_no)
values('cccccccc-cccc-4ccc-8ccc-cccccccccccc','11111111-1111-4111-8111-111111111111',1);
select set_config('request.jwt.claim.sub','11111111-1111-4111-8111-111111111111',false);
do $$ begin
  begin
    perform public.leave_room('cccccccc-cccc-4ccc-8ccc-cccccccccccc');
    raise exception 'playing room unexpectedly allowed leave';
  exception when others then
    if sqlerrm = 'playing room unexpectedly allowed leave' then raise; end if;
  end;
end $$;
