// Non-shipping JNI boundary for a synthetic two-device OpenMLS smoke test.
use jni::objects::{JByteArray, JClass};
use jni::sys::jobjectArray;
use jni::JNIEnv;
use std::{panic, ptr};

#[unsafe(no_mangle)]
pub extern "system" fn Java_kz_uniplan_e2eprobe_NativeMls_exchange(
    mut env: JNIEnv,
    _class: JClass,
    left: JByteArray,
    right: JByteArray,
) -> jobjectArray {
    if !matches!(env.get_array_length(&left), Ok(1..=65536))
        || !matches!(env.get_array_length(&right), Ok(1..=65536))
    {
        let _ = env.throw_new("java/lang/IllegalArgumentException", "Invalid fixture payload length");
        return ptr::null_mut();
    }
    let (Ok(left), Ok(right)) = (env.convert_byte_array(&left), env.convert_byte_array(&right)) else {
        return ptr::null_mut(); // JNI retains an allocation error, if raised.
    };
    let result = panic::catch_unwind(|| {
        uniplan_openmls_host_proof::synthetic_jni_round_trip(&left, &right)
    });
    let Ok(result) = result else {
        let _ = env.throw_new("java/lang/IllegalStateException", "OpenMLS smoke failed");
        return ptr::null_mut();
    };
    let Ok(output) = env.new_object_array(4, "[B", jni::objects::JObject::null()) else {
        return ptr::null_mut();
    };
    for (index, bytes) in result.iter().enumerate() {
        let Ok(item) = env.byte_array_from_slice(bytes) else {
            return ptr::null_mut();
        };
        if env.set_object_array_element(&output, index as i32, item).is_err() {
            return ptr::null_mut();
        }
    }
    output.into_raw()
}
