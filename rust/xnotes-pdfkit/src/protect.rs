//! Full rewrites for password-protected PDFs, including their embedded files.

use std::{fs, sync::Arc};
use std::panic::catch_unwind;

use jni::{JNIEnv, objects::{JByteArray, JClass, JIntArray, JString}, sys::{jboolean, jbyteArray, jint}};
use pdfcraft_cos::{Document, SaveOptions, write_full};
use pdfcraft_crypt::{Algorithm, NewEncryption, effective_password};

fn encrypt(
    bytes: Vec<u8>, password: &str, owner: &str, permissions: i32, seed: [u8; 32],
) -> Result<Vec<u8>, String> {
    // Match the effective-password checks in pdfcraft's engine protection options.
    let algorithm = Algorithm::Aes256;
    let user = effective_password(algorithm, password);
    let admin = effective_password(algorithm, owner);
    if user.is_empty() || admin.is_empty() || user == admin {
        return Err("Invalid PDF protection passwords".into());
    }
    let mut doc = Document::open(Arc::new(bytes)).map_err(|e| e.to_string())?;
    // The fast-save marker describes unfiltered offsets. The standard attachment stays in the catalog.
    doc.trailer_mut().remove(b"XNotes");
    doc.set_version("2.0");
    doc.set_encryption(&NewEncryption {
        algorithm, user_password: password, owner_password: owner, permissions,
        encrypt_metadata: true, seed,
    }).map_err(|e| e.to_string())?;
    write_full(&doc, &SaveOptions::default()).map_err(|e| e.to_string())
}

fn decrypt(bytes: Vec<u8>, password: &str) -> Result<(Vec<u8>, i32), String> {
    let mut doc = Document::open_with_password(Arc::new(bytes), Some(password))
        .map_err(|e| e.to_string())?;
    let permissions = doc.permissions().ok_or("Expected an encrypted PDF")?;
    // Revision 2 had no separate high-quality printing or later editing permissions.
    let bits = if permissions.revision == 2 {
        (permissions.bits & !0xf00) | if permissions.bits & 4 != 0 { 0x800 } else { 0 }
    } else {
        permissions.bits
    };
    doc.trailer_mut().remove(b"XNotes");
    doc.remove_encryption();
    let out = write_full(&doc, &SaveOptions::default()).map_err(|e| e.to_string())?;
    Ok((out, bits))
}

fn string(env: &mut JNIEnv, value: &JString) -> Result<String, String> {
    env.get_string(value).map(Into::into).map_err(|e| e.to_string())
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_xnotes_platform_PdfPasswordNative_preparedPassword(
    mut env: JNIEnv, _: JClass, password: JString,
) -> jbyteArray {
    let Ok(password) = string(&mut env, &password) else { return std::ptr::null_mut() };
    let Ok(bytes) = catch_unwind(|| effective_password(Algorithm::Aes256, &password)) else {
        return std::ptr::null_mut();
    };
    env.byte_array_from_slice(&bytes).map(|a| a.into_raw()).unwrap_or(std::ptr::null_mut())
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_xnotes_platform_PdfPasswordNative_encrypt(
    mut env: JNIEnv, _: JClass, input: JString, output: JString, password: JString,
    owner: JString, permissions: jint, seed: JByteArray,
) -> jboolean {
    let args = (|| -> Result<_, String> {
        Ok((
            string(&mut env, &input)?, string(&mut env, &output)?, string(&mut env, &password)?,
            string(&mut env, &owner)?,
            <[u8; 32]>::try_from(env.convert_byte_array(&seed).map_err(|e| e.to_string())?)
                .map_err(|_| "Invalid entropy length".to_string())?,
        ))
    })();
    let Ok((input, output, password, owner, seed)) = args else { return 0 };
    catch_unwind(|| -> Result<(), String> {
        let bytes = fs::read(input).map_err(|e| e.to_string())?;
        let encrypted = encrypt(bytes, &password, &owner, permissions, seed)?;
        fs::write(output, encrypted).map_err(|e| e.to_string())
    }).is_ok_and(|result| result.is_ok()) as jboolean
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_xnotes_platform_PdfPasswordNative_decrypt(
    mut env: JNIEnv, _: JClass, input: JString, output: JString, password: JString, permissions: JIntArray,
) -> jboolean {
    let args = (|| -> Result<_, String> {
        Ok((string(&mut env, &input)?, string(&mut env, &output)?, string(&mut env, &password)?))
    })();
    let Ok((input, output, password)) = args else { return 0 };
    let result = catch_unwind(|| -> Result<i32, String> {
        let bytes = fs::read(input).map_err(|e| e.to_string())?;
        let (plain, bits) = decrypt(bytes, &password)?;
        fs::write(output, plain).map_err(|e| e.to_string())?;
        Ok(bits)
    });
    let Ok(Ok(bits)) = result else { return 0 };
    env.set_int_array_region(&permissions, 0, &[bits]).is_ok() as jboolean
}

#[cfg(test)]
mod tests {
    use super::*;

    fn fixture() -> Vec<u8> {
        include_bytes!("../../../app/src/androidTest/assets/fixtures/text3.pdf").to_vec()
    }

    #[test]
    fn aes256_round_trip_preserves_pages_and_permissions() {
        let protected = encrypt(fixture(), "1234", "owner", 4, [7; 32]).unwrap();
        let doc = Document::open_with_password(Arc::new(protected.clone()), Some("1234")).unwrap();
        let permissions = doc.permissions().unwrap();
        assert_eq!(permissions.revision, 6);
        assert!(!permissions.owner);
        assert!(permissions.print());
        assert_eq!(permissions.bits & 16, 0);
        let (plain, _) = decrypt(protected, "1234").unwrap();
        let opened = Document::open(Arc::new(plain)).unwrap();
        assert!(opened.security().is_none());
        assert_eq!(pdfcraft_model::pages(&opened).len(), 3);
    }

    #[test]
    fn compression_keeps_the_password_and_viewer_permissions() {
        let protected = encrypt(fixture(), "1234", "owner", 4, [10; 32]).unwrap();
        let (smaller, _) = crate::optimize::compress(
            protected, Some("1234"), crate::optimize::Preset::Email, &mut |_| true,
        ).unwrap();
        assert!(Document::open(Arc::new(smaller.clone())).is_err());
        let copy = Document::open_with_password(Arc::new(smaller), Some("1234")).unwrap();
        let permissions = copy.permissions().unwrap();
        assert!(!permissions.owner);
        assert!(permissions.print());
        assert_eq!(permissions.bits & 16, 0);
        assert_eq!(pdfcraft_model::pages(&copy).len(), 3);
    }

    #[test]
    fn wrong_and_empty_passwords_fail() {
        let protected = encrypt(fixture(), "1234", "owner", -1, [8; 32]).unwrap();
        assert!(decrypt(protected.clone(), "wrong").is_err());
        assert!(Document::open(Arc::new(protected)).is_err());
        assert!(encrypt(fixture(), "\u{00ad}", "owner", -1, [9; 32]).is_err());
    }
}
