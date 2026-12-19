//! Bounded ARGB box blur. No Android objects, global state, allocation or I/O.
//! Host and Android use the same Rust object. Only bridge.c calls this private ABI.
#![no_std]
use core::slice;

extern "C" { fn abort() -> !; }
#[panic_handler]
fn panic(_: &core::panic::PanicInfo<'_>) -> ! { unsafe { abort() } }

// Floor(x/d) for x <= 255*d and d <= 13005: rounding the multiplier up
// introduces error < x/2^36 < 1/d. x * MULT[d] fits in u64.
const fn multipliers() -> [u64; 13006] {
    let mut m = [0; 13006];
    let mut i = 1;
    while i < m.len() {
        m[i] = ((1u64 << 36) + i as u64 - 1) / i as u64;
        i += 1;
    }
    m
}
static MULT: [u64; 13006] = multipliers();
#[inline(always)]
fn quotient(x: u32, mul: u64) -> u32 { ((x as u64 * mul) >> 36) as u32 }

#[inline(always)]
fn weighted(c: u32) -> [u32; 4] {
    let a = c >> 24;
    [a, ((c>>16)&255)*a, ((c>>8)&255)*a, (c&255)*a]
}

fn lines<const HORIZONTAL: bool>(src: &[u32], dst: &mut [u32],
                                w: usize, h: usize, r: usize, first: usize) {
    let (len, count, step, stride, edge) = if HORIZONTAL {
        (w,h,1,w,first+r)
    } else {
        (h,w,w,1,first)
    };
    let inv_n = MULT[2*r+1];
    // Transparent padding and growing support: the first window can only
    // touch one nonzero pixel. Beyond the growing support dst is still zero.
    for l in edge..count-edge {
        let start = l*stride;
        let mut sum = weighted(src[start+(first+r)*step]);
        for i in first..len-first {
            let idx = start+i*step;
            let [a,red,g,b] = sum;
            let inv = MULT[a as usize]; // M[0] == 0
            dst[idx] = (quotient(a,inv_n)<<24) | (quotient(red,inv)<<16)
                     | (quotient(g,inv)<<8) | quotient(b,inv);
            if i+1+r < len {
                let add = weighted(src[idx+(1+r)*step]);
                for j in 0..4 { sum[j] += add[j]; }
            }
            if i>=r {
                let rem = weighted(src[idx-r*step]);
                for j in 0..4 { sum[j] -= rem[j]; }
            }
        }
    }
}

fn blur(input: &[u32], px: &mut [u32], tmp: &mut [u32], w: usize, h: usize, pad: usize) {
    let width = w+2*pad;
    let height = h+2*pad;
    for y in 0..h {
        for x in 0..w { px[(y+pad)*width + x+pad] = input[y*w+x] | 0xff000000; }
    }
    let r = pad / 3;
    for pass in 1..=3 {
        lines::<true>(px,tmp,width,height,r,pad-pass*r);
        lines::<false>(tmp,px,width,height,r,pad-pass*r);
    }
    let mut seed = 0x2545f491u32;
    for pixel in px {
        let c = *pixel;
        let mut a = c>>24;
        if a==0 { continue; }
        if a!=255 {
            let t = a as f32 / 255.0;
            a = (255.0*t*t*(3.0-2.0*t)+0.5) as u32;
        }
        seed = seed.wrapping_mul(1664525).wrapping_add(1013904223);
        let n = ((seed>>24)%5) as i32 - 2;
        let channel = |x: u32| (((x & 255) as i32+n).clamp(0,255)) as u32;
        *pixel = (a<<24)|(channel(c>>16)<<16)|(channel(c>>8)<<8)|channel(c);
    }
}

/// # Safety
/// Caller provides a uniquely owned, zero initialized block of exactly
/// count aligned u32 values, its first w*h items holding the source.
#[no_mangle]
pub unsafe extern "C" fn hg_blur(data: *mut u32, count: usize, w: usize, h: usize, pad: usize) -> i32 {
    if data.is_null() || !(1..=64).contains(&w) || !(1..=128).contains(&h)
        || !matches!(pad,12|22|36|56|76) { return 0; }
    let area = (w+2*pad)*(h+2*pad);
    if count != w*h+2*area { return 0; }
    let buffer = unsafe { slice::from_raw_parts_mut(data, count) };
    let (input, rest) = buffer.split_at_mut(w*h);
    let (out, temp) = rest.split_at_mut(area);
    blur(input,out,temp,w,h,pad);
    1
}
