import { test, before, after, beforeEach } from 'node:test';
import { readFileSync } from 'node:fs';
import { initializeTestEnvironment, assertSucceeds as ok, assertFails as no } from '@firebase/rules-unit-testing';
import { doc, collection, getDoc, getDocs, setDoc, updateDoc, deleteDoc, query, where, arrayUnion, arrayRemove, deleteField, serverTimestamp, Timestamp, Bytes, FieldPath } from 'firebase/firestore';

let env;
before(async () => { env = await initializeTestEnvironment({ projectId: 'demo-sift', firestore: { rules: readFileSync(new URL('../firestore.rules', import.meta.url), 'utf8') } }); });
after(() => env.cleanup());

const as = (uid, email, verified = true) => env.authenticatedContext(uid, { email, email_verified: verified }).firestore();
const me = () => as('me', 'me@x.in');
const her = () => as('her', 'her@x.in');
const stranger = () => as('eve', 'eve@x.in');
const p = (db) => doc(db, 'profiles/p');
const sub = (db, path) => doc(db, 'profiles/p/' + path);
const bytes = Bytes.fromUint8Array(new Uint8Array([1, 2, 3]));
const batch = (uid) => ({ uid, device: 'd', at: serverTimestamp(), data: bytes });

beforeEach(async () => {
  await env.clearFirestore();
  await ok(setDoc(p(me()), { owner: 'me', members: ['me'], invited: [], emails: { me: 'me@x.in' } }));
  await ok(setDoc(sub(me(), 'devices/mine'), { uid: 'me', name: 'a', publicKey: bytes }));
  await ok(setDoc(sub(me(), 'keys/mine'), { wrapped: bytes }));
  await ok(setDoc(sub(me(), 'secret/recovery'), { locked: bytes }));
  await ok(setDoc(sub(me(), 'batches/b1'), batch('me')));
});

const invite = () => ok(updateDoc(p(me()), { invited: arrayUnion('her@x.in') }));
const join = async () => { await invite(); await ok(updateDoc(p(her()), 'members', arrayUnion('her'), new FieldPath('emails', 'her'), 'her@x.in')); await ok(setDoc(sub(her(), 'devices/hers'), { uid: 'her', name: 'b', publicKey: bytes })); };

test('a stranger sees and changes nothing', async () => {
  await no(getDoc(p(stranger())));
  for (const path of ['batches/b1', 'keys/mine', 'devices/mine', 'secret/recovery']) await no(getDoc(sub(stranger(), path)));
  await no(setDoc(sub(stranger(), 'batches/x'), batch('eve')));
  await no(updateDoc(p(stranger()), { members: arrayUnion('eve') }));
  await no(deleteDoc(p(stranger())));
  await no(getDocs(collection(stranger(), 'profiles')));
});

test('nobody signed out gets anything', async () => {
  await no(getDoc(p(env.unauthenticatedContext().firestore())));
});

test('no one can create a profile in another name or with others in it', async () => {
  await no(setDoc(doc(stranger(), 'profiles/q'), { owner: 'me', members: ['me'], invited: [], emails: {} }));
  await no(setDoc(doc(stranger(), 'profiles/q'), { owner: 'eve', members: ['eve', 'me'], invited: [], emails: {} }));
});

test('each person can list their own and invited profiles', async () => {
  await ok(getDocs(query(collection(me(), 'profiles'), where('members', 'array-contains', 'me'))));
  await invite();
  await ok(getDocs(query(collection(her(), 'profiles'), where('invited', 'array-contains', 'her@x.in'))));
  await no(getDocs(query(collection(stranger(), 'profiles'), where('members', 'array-contains', 'me'))));
  await no(getDocs(query(collection(stranger(), 'profiles'), where('invited', 'array-contains', 'her@x.in'))));
});

test('an invited person adds only themselves, with a verified email', async () => {
  await invite();
  await no(updateDoc(p(as('her', 'her@x.in', false)), 'members', arrayUnion('her'), new FieldPath('emails', 'her'), 'her@x.in'));
  await no(updateDoc(p(her()), { members: arrayUnion('eve') }));
  await no(updateDoc(p(her()), 'members', arrayUnion('her'), new FieldPath('emails', 'her'), 'her@x.in', 'owner', 'her'));
  await no(updateDoc(p(her()), 'members', arrayUnion('her'), new FieldPath('emails', 'her'), 'her@x.in', new FieldPath('emails', 'me'), 'fake@x.in'));
  await no(getDoc(sub(her(), 'batches/b1')));
  await ok(updateDoc(p(her()), 'members', arrayUnion('her'), new FieldPath('emails', 'her'), 'her@x.in'));
  await ok(getDoc(sub(her(), 'batches/b1')));
});

test('a member adds data as themselves and never rewrites it', async () => {
  await join();
  await ok(setDoc(sub(her(), 'batches/b2'), batch('her')));
  await no(setDoc(sub(her(), 'batches/b3'), batch('me')));
  await no(setDoc(sub(her(), 'batches/b4'), { ...batch('her'), at: Timestamp.fromMillis(0) }));
  await no(setDoc(sub(her(), 'batches/b1'), batch('her')));
  await no(deleteDoc(sub(her(), 'batches/b1')));
});

test('a member cannot take over', async () => {
  await join();
  await no(updateDoc(p(her()), { owner: 'her' }));
  await no(updateDoc(p(her()), { invited: arrayUnion('eve@x.in') }));
  await no(updateDoc(p(her()), { members: arrayRemove('me') }));
  await no(deleteDoc(p(her())));
  await no(setDoc(sub(her(), 'keys/mine'), { wrapped: bytes }));
  await no(setDoc(sub(her(), 'secret/recovery'), { locked: bytes }));
  await no(deleteDoc(sub(her(), 'devices/mine')));
  await no(setDoc(sub(her(), 'devices/fake'), { uid: 'me', name: 'x', publicKey: bytes }));
});

test('keys go from the owner, or between one person\'s own phones', async () => {
  await join();
  await ok(setDoc(sub(her(), 'keys/hers'), { wrapped: bytes }));
  await ok(setDoc(sub(me(), 'keys/hers'), { wrapped: bytes }));
});

test('a removed person reads nothing more', async () => {
  await join();
  await ok(updateDoc(p(me()), 'invited', arrayRemove('her@x.in'), 'members', arrayRemove('her'), new FieldPath('emails', 'her'), deleteField()));
  await no(getDoc(p(her())));
  await no(getDoc(sub(her(), 'batches/b1')));
  await no(setDoc(sub(her(), 'batches/b9'), batch('her')));
});

test('a member can leave, removing only themselves', async () => {
  await join();
  await ok(deleteDoc(sub(her(), 'devices/hers')));
  await no(updateDoc(p(her()), 'members', arrayRemove('her', 'me')));
  await ok(updateDoc(p(her()), 'invited', arrayRemove('her@x.in'), 'members', arrayRemove('her'), new FieldPath('emails', 'her'), deleteField()));
});

test('the owner can delete everything, contents first', async () => {
  for (const path of ['batches/b1', 'keys/mine', 'devices/mine', 'secret/recovery']) await ok(deleteDoc(sub(me(), path)));
  await ok(deleteDoc(p(me())));
  await ok(getDoc(p(me())));
});
