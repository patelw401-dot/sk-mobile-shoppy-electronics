import React, {useEffect, useRef, useState} from 'react';
import {RecaptchaVerifier, signInWithPhoneNumber} from 'firebase/auth';
import {auth} from '../firebase';
import {indianPhone, phoneError} from '../phoneLogin.js';

export default function MobileLogin({onSuccess}) {
  const [phone,setPhone] = useState('');
  const [otp,setOtp] = useState('');
  const [sent,setSent] = useState(null);
  const [error,setError] = useState('');
  const [busy,setBusy] = useState(false);
  const [wait,setWait] = useState(0);
  const captcha = useRef(null);
  const verifier = useRef(null);
  const running = useRef(false);
  const mounted = useRef(false);
  useEffect(() => {
    mounted.current = true;
    return () => {
      mounted.current = false;
      verifier.current?.clear();
      verifier.current = null;
    };
  }, []);
  useEffect(() => {
    if (!wait) return;
    const timer = setTimeout(() => setWait(wait - 1), 1000);
    return () => clearTimeout(timer);
  }, [wait]);

  async function submit(send) {
    if (running.current || auth.currentUser || (send && wait)) return;
    const number = indianPhone(phone);
    if (!number) return setError(phoneError('auth/invalid-phone-number'));
    if (!send && !/^[0-9]{6}$/.test(otp)) return setError('Enter all six digits.');
    running.current = true;
    setBusy(true);
    setError('');
    try {
      if (send) {
        setOtp('');
        setSent(null);
        verifier.current = new RecaptchaVerifier(auth, captcha.current, {size:'invisible'});
        const confirmation = await signInWithPhoneNumber(auth,number,verifier.current);
        if (mounted.current) {
          setWait(60);
          setSent(confirmation);
        }
      } else {
        const result = await sent.confirm(otp);
        if (result.user.phoneNumber === number) onSuccess?.();
      }
    } catch (e) {
      if (mounted.current) setError(phoneError(e.code));
    } finally {
      verifier.current?.clear();
      verifier.current = null;
      running.current = false;
      if (mounted.current) setBusy(false);
    }
  }

  return <form className="space-y-4" onSubmit={e=>{e.preventDefault();submit(!sent);}}>
    <p className="text-xs text-gray-300">Use your original sign-in method for previous orders. A new number can create a separate account.</p>
    <label className="block text-sm">Mobile number (+91)
      <input className="mt-2 block w-full rounded-lg bg-black p-3 text-white border border-neutral-700" type="tel"
        autoComplete="tel-national" placeholder="10-digit Indian mobile number" maxLength={18}
        disabled={!!sent || busy} required value={phone} onChange={e=>setPhone(e.target.value)}/>
    </label>
    {sent ? <label className="block text-sm">Enter the 6-digit SMS code
      <input className="mt-2 block w-full rounded-lg bg-black p-3 tracking-widest text-white border border-neutral-700"
        inputMode="numeric" autoComplete="one-time-code" maxLength={6} required disabled={busy}
        value={otp} onChange={e=>setOtp(e.target.value.replace(/[^0-9]/g,''))}/>
    </label> : <p className="text-xs text-gray-300">By requesting an SMS you agree that Google will receive and store your number to prevent abuse. SMS rates may apply.</p>}
    <div ref={captcha}/>
    {error && <p role="alert" className="text-sm text-red-300">{error}</p>}
    <button className="gold-btn w-full disabled:opacity-50" type="submit" disabled={busy || (!sent && wait>0)}>
      {busy?'Please wait…':sent?'Verify and sign in':wait?'Try again in '+wait+'s':'Send OTP'}
    </button>
    {sent && <div className="flex justify-between text-sm text-[#D4AF37]">
      <button type="button" disabled={busy} onClick={()=>{setOtp('');setSent(null);setError('');}}>Change number</button>
      <button type="button" disabled={busy || wait>0} onClick={()=>submit(true)}>{wait?'Resend in '+wait+'s':'Resend OTP'}</button>
    </div>}
  </form>;
}
