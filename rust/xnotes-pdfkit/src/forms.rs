//! Filling PDF forms, on pdfcraft's `forms` crate.
//!
//! A form's fields are listed with their widgets' rectangles and tab order, so the Kotlin editor
//! can lay its own field over the page's and step through them. Values are written by
//! [`pdfcraft_forms::set_value`], which draws fresh appearance streams, so every reader shows them,
//! not just the ones that redraw fields themselves.
//!
//! A printed blank (no fields, just lines and boxes) is read by [`pdfcraft_forms::detect`] and can
//! be made fillable. Flattening burns the values into the pages and removes the fields, as courts
//! often ask; Clear form puts every field back to its default.
//!
//! The JNI surface for `com.xnotes.platform.PdfFormsNative` is here too, beside the logic it
//! exposes, and answers JSON the way [`crate::jni`] does.

use pdfcraft_forms::detect::{Candidate, Kind, Word};
use pdfcraft_forms::{Field, FieldKind, FieldProps, FieldValue, NewField, af, flags};
use serde::{Deserialize, Serialize};

use crate::Session;

/// One widget of a field: where it sits and whether it is on.
#[derive(Serialize, Debug, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct FormWidget {
    /// Its number among the field's widgets, as [`FormValue::Widget`] names it.
    pub index: usize,
    /// 0-based page.
    pub page: usize,
    /// `[x0, y0, x1, y1]` in user space.
    pub rect: [f64; 4],
    /// Check boxes and radio buttons: the state that turns this one on.
    pub on_state: Option<String>,
    pub on: bool,
    /// Its place in the document's tab order.
    pub tab: usize,
    pub read_only: bool,
}

/// A field as the Kotlin form editor shows it.
#[derive(Serialize, Debug, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct FormField {
    pub name: String,
    /// `text`, `date`, `checkbox`, `radio`, `combo`, `list`, `button` or `signature`.
    pub kind: String,
    /// Text: the text. Check box and radio: the selected state. Choice: the selected export values.
    pub value: Vec<String>,
    /// The value as one line, choices by their shown text.
    pub display: String,
    /// Choice options, `[export, shown]`.
    pub options: Vec<[String; 2]>,
    pub read_only: bool,
    pub required: bool,
    pub multiline: bool,
    pub password: bool,
    pub comb: bool,
    pub max_len: Option<usize>,
    /// A combo box the user may type their own value into.
    pub editable: bool,
    pub multi_select: bool,
    /// 0 left, 1 centred, 2 right.
    pub quadding: i64,
    /// The text size its default appearance asks for; 0 is Acrobat's auto size.
    pub font_size: f64,
    pub tooltip: Option<String>,
    /// Date fields: the format their script shows dates in (`dd/mm/yyyy`).
    pub date_format: Option<String>,
    pub widgets: Vec<FormWidget>,
}

/// A value for a field, as Kotlin sends it: `{"text": "…"}`, `{"check": true}`,
/// `{"widget": 1}`, `{"radio": "Yes"}` or `{"choice": ["fr"]}`.
#[derive(Deserialize, Debug, PartialEq)]
#[serde(rename_all = "lowercase")]
pub enum FormValue {
    Text(String),
    Check(bool),
    Widget(usize),
    Radio(Option<String>),
    Choice(Vec<String>),
}

impl FormValue {
    fn into_field_value(self) -> FieldValue {
        match self {
            FormValue::Text(t) => FieldValue::Text(t),
            FormValue::Check(c) => FieldValue::Check(c),
            FormValue::Widget(i) => FieldValue::Widget(i),
            FormValue::Radio(s) => FieldValue::Radio(s),
            FormValue::Choice(c) => FieldValue::Choice(c),
        }
    }
}

/// Where a printed blank seems to ask for an answer.
#[derive(Serialize, Deserialize, Debug, PartialEq, Clone)]
#[serde(rename_all = "camelCase")]
pub struct FormBlank {
    /// `text`, `checkbox` or `comb`.
    pub kind: String,
    pub rect: [f64; 4],
    /// From the label beside it.
    pub name: String,
    /// Comb fields: how many cells.
    #[serde(default)]
    pub cells: usize,
}

impl Session {
    /// The form's fields that have a widget on a page, in tab order.
    pub fn form_fields(&self) -> Vec<FormField> {
        let mut out: Vec<FormField> = pdfcraft_forms::fields(&self.doc).iter().filter_map(form_field).collect();
        out.sort_by_key(|f| f.widgets.iter().map(|w| w.tab).min().unwrap_or(usize::MAX));
        out
    }

    /// Puts `value` in field `name` with new appearances, and answers every field as it now is
    /// (a calculated field may have changed with it).
    pub fn form_set(&mut self, name: &str, value: FormValue) -> Result<Vec<FormField>, String> {
        let value = value.into_field_value();
        self.change(|doc| pdfcraft_forms::set_value(doc, name, &value).map_err(|e| e.to_string()))?;
        Ok(self.form_fields())
    }

    /// Clear form: every field back to its default. Returns how many changed.
    pub fn form_reset(&mut self) -> Result<usize, String> {
        self.change(|doc| pdfcraft_forms::reset(doc, None).map_err(|e| e.to_string()))
    }

    /// Burns every field's value into its page and removes the fields. Returns how many widgets
    /// were merged. The next save rewrites the whole file, so the fillable revision is not kept
    /// underneath.
    pub fn form_flatten(&mut self) -> Result<usize, String> {
        let pages: Vec<usize> = (0..self.page_count()).collect();
        let merged = self.change(|doc| pdfcraft_edit::flatten(doc, &pages, false, true).map_err(|e| e.to_string()))?;
        self.needs_full_save = true;
        Ok(merged)
    }

    /// Where printed page `page` seems to ask for answers: underscore runs, rules, empty boxes,
    /// comb cells and small squares, named from the labels beside them. Places that already have
    /// a field are left out.
    pub fn form_detect(&self, page: usize) -> Result<Vec<FormBlank>, String> {
        if page >= self.page_count() {
            return Err(format!("page {} does not exist", page + 1));
        }
        let lines = pdfcraft_edit::text_lines(&self.doc, page).map_err(|e| e.to_string())?;
        let words: Vec<Word> = lines.iter().flat_map(|l| line_words(&l.text, l.rect, &l.ink)).collect();
        let shapes = pdfcraft_forms::detect::page_shapes(&self.doc, page);
        let all = pdfcraft_forms::fields(&self.doc);
        let existing: Vec<[f64; 4]> = all.iter().flat_map(|f| f.widgets.iter()).filter(|w| w.page == Some(page)).map(|w| w.rect).collect();
        let taken: Vec<String> = all.iter().map(|f| f.name.clone()).collect();
        Ok(pdfcraft_forms::detect::detect(&words, &shapes, &existing, &taken).into_iter().map(blank).collect())
    }

    /// Make fillable: adds a real field at each of `blanks` on `page`, as one edit. Returns their
    /// names.
    pub fn form_add(&mut self, page: usize, blanks: &[FormBlank]) -> Result<Vec<String>, String> {
        self.change(|doc| {
            let mut names = Vec::with_capacity(blanks.len());
            for b in blanks {
                let kind = if b.kind == "checkbox" { NewField::CheckBox } else { NewField::Text { multiline: false } };
                let wanted = Some(b.name.as_str()).filter(|n| !n.trim().is_empty());
                let name = pdfcraft_forms::add_field(doc, page, b.rect, &kind, wanted)
                    // A label already taken by another field: let pdfcraft number a free name.
                    .or_else(|_| pdfcraft_forms::add_field(doc, page, b.rect, &kind, None))
                    .map_err(|e| e.to_string())?;
                if b.kind == "comb" && b.cells > 0 {
                    let props = FieldProps { max_len: Some(Some(b.cells)), flags: vec![(flags::COMB, true)], ..Default::default() };
                    pdfcraft_forms::set_props(doc, &name, &props).map_err(|e| e.to_string())?;
                }
                names.push(name);
            }
            Ok(names)
        })
    }
}

fn kind_name(f: &Field) -> &'static str {
    match f.kind {
        FieldKind::Text if matches!(f.actions.format, af::Format::Date(_)) => "date",
        FieldKind::Text => "text",
        FieldKind::CheckBox => "checkbox",
        FieldKind::Radio => "radio",
        FieldKind::Combo => "combo",
        FieldKind::List => "list",
        FieldKind::PushButton => "button",
        FieldKind::Signature => "signature",
    }
}

/// `f` as the editor shows it; `None` when none of its widgets is on a page, or all are hidden.
fn form_field(f: &Field) -> Option<FormField> {
    let widgets: Vec<FormWidget> = f
        .widgets
        .iter()
        .enumerate()
        .filter(|(_, w)| !w.hidden)
        .filter_map(|(index, w)| {
            Some(FormWidget {
                index,
                page: w.page?,
                rect: w.rect,
                on_state: w.on_state.clone(),
                on: f.widget_on(index),
                tab: w.tab,
                read_only: w.read_only,
            })
        })
        .collect();
    if widgets.is_empty() {
        return None;
    }
    let date_format = match &f.actions.format {
        af::Format::Date(fmt) => Some(fmt.clone()),
        _ => None,
    };
    Some(FormField {
        name: f.name.clone(),
        kind: kind_name(f).to_owned(),
        value: f.value.clone(),
        display: f.display_value(),
        options: f.options.iter().map(|(e, d)| [e.clone(), d.clone()]).collect(),
        read_only: f.read_only(),
        required: f.has(flags::REQUIRED),
        multiline: f.has(flags::MULTILINE),
        password: f.has(flags::PASSWORD),
        comb: f.is_comb(),
        max_len: f.max_len,
        editable: f.has(flags::EDIT),
        multi_select: f.has(flags::MULTI_SELECT),
        quadding: f.quadding,
        font_size: da_size(&f.da),
        tooltip: f.tooltip.clone(),
        date_format,
        widgets,
    })
}

/// The size a default appearance string (`/Helv 10 Tf 0 g`) sets; 0 (auto) when it sets none.
pub fn da_size(da: &str) -> f64 {
    let tokens: Vec<&str> = da.split_whitespace().collect();
    tokens
        .iter()
        .rposition(|t| *t == "Tf")
        .and_then(|i| i.checked_sub(1))
        .and_then(|i| tokens.get(i))
        .and_then(|t| t.parse::<f64>().ok())
        .filter(|s| s.is_finite() && *s >= 0.0)
        .unwrap_or(0.0)
}

/// A line of text as the words detection reads labels and blanks from: each word with its own
/// box when the line's word boxes match its words one for one, else the whole line as one.
pub fn line_words(text: &str, rect: [f64; 4], ink: &[[f64; 4]]) -> Vec<Word> {
    let parts: Vec<&str> = text.split_whitespace().collect();
    if parts.is_empty() {
        return Vec::new();
    }
    if parts.len() == ink.len() {
        parts.iter().zip(ink).map(|(t, r)| Word { text: (*t).to_owned(), rect: *r }).collect()
    } else {
        vec![Word { text: text.trim().to_owned(), rect }]
    }
}

fn blank(c: Candidate) -> FormBlank {
    let (kind, cells) = match c.kind {
        Kind::Text => ("text", 0),
        Kind::CheckBox => ("checkbox", 0),
        Kind::Comb { cells } => ("comb", cells),
    };
    FormBlank { kind: kind.to_owned(), rect: c.rect, name: c.name, cells }
}

// ── JNI: com.xnotes.platform.PdfFormsNative ─────────────────────────────────────────────────

mod bridge {
    use std::panic::{AssertUnwindSafe, catch_unwind};

    use jni::JNIEnv;
    use jni::objects::{JByteArray, JClass, JLongArray, JString};
    use jni::sys::{jbyteArray, jint, jlong, jstring};
    use serde::Serialize;

    use super::{FormBlank, FormValue};
    use crate::Session;

    fn answer<T: Serialize>(result: Result<T, String>) -> String {
        match result {
            Ok(v) => serde_json::json!({ "ok": v }).to_string(),
            Err(e) => serde_json::json!({ "error": e }).to_string(),
        }
    }

    fn guarded<T: Serialize>(f: impl FnOnce() -> Result<T, String>) -> String {
        match catch_unwind(AssertUnwindSafe(f)) {
            Ok(result) => answer(result),
            Err(_) => answer::<()>(Err("the PDF engine failed on this form".into())),
        }
    }

    fn to_jstring(env: &mut JNIEnv, s: String) -> jstring {
        env.new_string(s).map(|s| s.into_raw()).unwrap_or(std::ptr::null_mut())
    }

    fn read_string(env: &mut JNIEnv, s: &JString) -> Result<String, String> {
        env.get_string(s).map(Into::into).map_err(|e| e.to_string())
    }

    /// # Safety
    /// `handle` must come from `nativeOpen` here and not yet be closed.
    unsafe fn session<'a>(handle: jlong) -> Result<&'a mut Session, String> {
        if handle == 0 {
            return Err("the document is closed".into());
        }
        Ok(unsafe { &mut *(handle as *mut Session) })
    }

    #[unsafe(no_mangle)]
    pub extern "system" fn Java_com_xnotes_platform_PdfFormsNative_nativeOpen(mut env: JNIEnv, _: JClass, bytes: JByteArray, out: JLongArray) -> jstring {
        let result = (|| {
            let bytes = env.convert_byte_array(&bytes).map_err(|e| e.to_string())?;
            let session = catch_unwind(|| Session::open(bytes)).map_err(|_| "the PDF engine failed to open this document".to_string())??;
            let pages = session.page_count();
            let handle = Box::into_raw(Box::new(session)) as jlong;
            env.set_long_array_region(&out, 0, &[handle]).map_err(|e| e.to_string())?;
            Ok(pages)
        })();
        let json = answer(result);
        to_jstring(&mut env, json)
    }

    #[unsafe(no_mangle)]
    pub extern "system" fn Java_com_xnotes_platform_PdfFormsNative_nativeClose(_: JNIEnv, _: JClass, handle: jlong) {
        if handle != 0 {
            drop(unsafe { Box::from_raw(handle as *mut Session) });
        }
    }

    #[unsafe(no_mangle)]
    pub extern "system" fn Java_com_xnotes_platform_PdfFormsNative_nativeFields(mut env: JNIEnv, _: JClass, handle: jlong) -> jstring {
        let json = guarded(|| Ok(unsafe { session(handle) }?.form_fields()));
        to_jstring(&mut env, json)
    }

    /// `value` is a [`FormValue`] as JSON.
    #[unsafe(no_mangle)]
    pub extern "system" fn Java_com_xnotes_platform_PdfFormsNative_nativeSetValue(
        mut env: JNIEnv,
        _: JClass,
        handle: jlong,
        name: JString,
        value: JString,
    ) -> jstring {
        let args = read_string(&mut env, &name).and_then(|n| Ok((n, read_string(&mut env, &value)?)));
        let json = guarded(|| {
            let (name, value) = args?;
            let value: FormValue = serde_json::from_str(&value).map_err(|e| e.to_string())?;
            unsafe { session(handle) }?.form_set(&name, value)
        });
        to_jstring(&mut env, json)
    }

    #[unsafe(no_mangle)]
    pub extern "system" fn Java_com_xnotes_platform_PdfFormsNative_nativeReset(mut env: JNIEnv, _: JClass, handle: jlong) -> jstring {
        let json = guarded(|| unsafe { session(handle) }?.form_reset());
        to_jstring(&mut env, json)
    }

    #[unsafe(no_mangle)]
    pub extern "system" fn Java_com_xnotes_platform_PdfFormsNative_nativeFlatten(mut env: JNIEnv, _: JClass, handle: jlong) -> jstring {
        let json = guarded(|| unsafe { session(handle) }?.form_flatten());
        to_jstring(&mut env, json)
    }

    #[unsafe(no_mangle)]
    pub extern "system" fn Java_com_xnotes_platform_PdfFormsNative_nativeDetect(mut env: JNIEnv, _: JClass, handle: jlong, page: jint) -> jstring {
        let json = guarded(|| unsafe { session(handle) }?.form_detect(page as usize));
        to_jstring(&mut env, json)
    }

    /// `blanks` is a JSON array of [`FormBlank`].
    #[unsafe(no_mangle)]
    pub extern "system" fn Java_com_xnotes_platform_PdfFormsNative_nativeAddFields(
        mut env: JNIEnv,
        _: JClass,
        handle: jlong,
        page: jint,
        blanks: JString,
    ) -> jstring {
        let blanks = read_string(&mut env, &blanks);
        let json = guarded(|| {
            let blanks: Vec<FormBlank> = serde_json::from_str(&blanks?).map_err(|e| e.to_string())?;
            unsafe { session(handle) }?.form_add(page as usize, &blanks)
        });
        to_jstring(&mut env, json)
    }

    /// The saved bytes, which the session then reads as its new original; null when saving failed.
    #[unsafe(no_mangle)]
    pub extern "system" fn Java_com_xnotes_platform_PdfFormsNative_nativeSaveRebased(env: JNIEnv, _: JClass, handle: jlong) -> jbyteArray {
        let saved = catch_unwind(AssertUnwindSafe(|| unsafe { session(handle) }.and_then(|s| s.save_rebased())));
        match saved {
            Ok(Ok(bytes)) => env.byte_array_from_slice(&bytes).map(|a| a.into_raw()).unwrap_or(std::ptr::null_mut()),
            _ => std::ptr::null_mut(),
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    /// The app's form fixture: text fields `name` and `city`, check box `agree`, radio group
    /// `size` (S, L) and combo box `country` (ca, fr) on one 300 × 400 page.
    const FORM: &[u8] = include_bytes!("../../../app/src/androidTest/assets/fixtures/acroform.pdf");

    /// A one-page Letter PDF drawing `content`, with Helvetica as `/F1`.
    fn printed_page(content: &[u8]) -> Vec<u8> {
        let stream = [format!("<< /Length {} >>\nstream\n", content.len()).into_bytes(), content.to_vec(), b"\nendstream".to_vec()].concat();
        let objs: Vec<Vec<u8>> = vec![
            b"<< /Type /Catalog /Pages 2 0 R >>".to_vec(),
            b"<< /Type /Pages /Kids [3 0 R] /Count 1 >>".to_vec(),
            b"<< /Type /Page /Parent 2 0 R /MediaBox [0 0 612 792] /Contents 4 0 R /Resources << /Font << /F1 5 0 R >> >> >>".to_vec(),
            stream,
            b"<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>".to_vec(),
        ];
        let mut out = b"%PDF-1.7\n".to_vec();
        let mut offsets = Vec::new();
        for (i, body) in objs.iter().enumerate() {
            offsets.push(out.len());
            out.extend(format!("{} 0 obj\n", i + 1).bytes());
            out.extend(body);
            out.extend(b"\nendobj\n");
        }
        let xref = out.len();
        out.extend(format!("xref\n0 {}\n0000000000 65535 f \n", objs.len() + 1).bytes());
        for o in offsets {
            out.extend(format!("{o:010} 00000 n \n").bytes());
        }
        out.extend(format!("trailer\n<< /Size {} /Root 1 0 R >>\nstartxref\n{xref}\n%%EOF\n", objs.len() + 1).bytes());
        out
    }

    fn open() -> Session {
        Session::open(FORM.to_vec()).expect("the fixture opens")
    }

    fn field<'a>(all: &'a [FormField], name: &str) -> &'a FormField {
        all.iter().find(|f| f.name == name).unwrap_or_else(|| panic!("no field {name}"))
    }

    #[test]
    fn lists_the_fields_with_their_kinds_and_rectangles() {
        let s = open();
        let all = s.form_fields();
        let names: Vec<&str> = all.iter().map(|f| f.name.as_str()).collect();
        for n in ["name", "agree", "size", "country", "city"] {
            assert!(names.contains(&n), "{n} missing from {names:?}");
        }
        assert_eq!(field(&all, "name").kind, "text");
        assert_eq!(field(&all, "name").tooltip.as_deref(), Some("Your name"));
        assert_eq!(field(&all, "name").widgets[0].rect, [20.0, 350.0, 280.0, 372.0]);
        assert_eq!(field(&all, "agree").kind, "checkbox");
        assert_eq!(field(&all, "size").kind, "radio");
        assert_eq!(field(&all, "size").widgets.len(), 2);
        assert_eq!(field(&all, "country").kind, "combo");
        assert_eq!(field(&all, "country").options[1], ["fr".to_string(), "France".to_string()]);
    }

    #[test]
    fn the_listing_is_in_tab_order() {
        let all = open().form_fields();
        let tabs: Vec<usize> = all.iter().map(|f| f.widgets.iter().map(|w| w.tab).min().unwrap_or(usize::MAX)).collect();
        let mut sorted = tabs.clone();
        sorted.sort();
        assert_eq!(tabs, sorted);
    }

    #[test]
    fn fills_saves_and_reads_the_values_back() {
        let mut s = open();
        s.form_set("name", FormValue::Text("Udit Aswal".into())).expect("text");
        s.form_set("agree", FormValue::Check(true)).expect("check box");
        s.form_set("size", FormValue::Widget(1)).expect("radio");
        s.form_set("country", FormValue::Choice(vec!["fr".into()])).expect("choice");
        let bytes = s.save().expect("saves");

        let again = Session::open(bytes).expect("reopens");
        let all = again.form_fields();
        assert_eq!(field(&all, "name").value, ["Udit Aswal"]);
        assert!(field(&all, "agree").widgets[0].on);
        let size = field(&all, "size");
        assert!(!size.widgets[0].on && size.widgets[1].on);
        assert_eq!(field(&all, "country").display, "France");
    }

    #[test]
    fn a_filled_text_field_has_an_appearance_with_its_text() {
        let mut s = open();
        s.form_set("city", FormValue::Text("Dehradun".into())).expect("text");
        let bytes = s.save().expect("saves");
        let text = String::from_utf8_lossy(&bytes);
        assert!(text.contains("Dehradun"), "the value and its appearance stream are written");
        assert!(text.contains("/AP"), "the widget has an appearance");
    }

    #[test]
    fn a_refused_value_leaves_the_form_as_it_was() {
        let mut s = open();
        assert!(s.form_set("no such field", FormValue::Text("x".into())).is_err());
        assert!(!s.undo(), "nothing was recorded");
    }

    #[test]
    fn clear_form_empties_what_was_filled() {
        let mut s = open();
        s.form_set("name", FormValue::Text("Someone".into())).expect("text");
        s.form_reset().expect("reset");
        assert!(field(&s.form_fields(), "name").value.iter().all(|v| v.is_empty()));
    }

    #[test]
    fn flatten_leaves_no_fields_and_keeps_the_text() {
        let mut s = open();
        s.form_set("name", FormValue::Text("Flattened Name".into())).expect("text");
        assert!(s.form_flatten().expect("flattens") > 0);
        let bytes = s.save().expect("saves");
        // A full rewrite keeps only what the pages reach: the value is still there, drawn by the
        // appearance the page now paints itself, while the field that held it is gone.
        assert!(String::from_utf8_lossy(&bytes).contains("Flattened Name"), "the text stays visible");
        let again = Session::open(bytes).expect("reopens");
        assert!(again.form_fields().is_empty(), "no fields are left");
        assert!(pdfcraft_forms::fields(&again.doc).is_empty());
    }

    #[test]
    fn make_fillable_adds_real_fields() {
        let mut s = open();
        let before = s.form_fields().len();
        let blanks = vec![
            FormBlank { kind: "text".into(), rect: [20.0, 100.0, 200.0, 118.0], name: "Address".into(), cells: 0 },
            FormBlank { kind: "checkbox".into(), rect: [20.0, 60.0, 32.0, 72.0], name: "Married".into(), cells: 0 },
            FormBlank { kind: "comb".into(), rect: [20.0, 20.0, 140.0, 38.0], name: "PIN".into(), cells: 6 },
        ];
        let names = s.form_add(0, &blanks).expect("adds");
        assert_eq!(names.len(), 3);
        let all = s.form_fields();
        assert_eq!(all.len(), before + 3);
        assert_eq!(field(&all, "PIN").max_len, Some(6));
        assert!(field(&all, "PIN").comb);
        assert_eq!(field(&all, "Married").kind, "checkbox");
    }

    #[test]
    fn a_taken_name_gets_a_free_one() {
        let mut s = open();
        let names = s.form_add(0, &[FormBlank { kind: "text".into(), rect: [20.0, 100.0, 200.0, 118.0], name: "name".into(), cells: 0 }]).expect("adds");
        assert_ne!(names[0], "name");
    }

    #[test]
    fn reads_the_size_from_the_default_appearance() {
        assert_eq!(da_size("/Helv 10 Tf 0 g"), 10.0);
        assert_eq!(da_size("/Helv 0 Tf 0 g"), 0.0);
        assert_eq!(da_size("0 g"), 0.0);
        assert_eq!(da_size(""), 0.0);
    }

    #[test]
    fn splits_a_line_into_words_only_when_the_boxes_match() {
        let two = line_words("Name: ______", [0.0, 0.0, 100.0, 10.0], &[[0.0, 0.0, 30.0, 10.0], [35.0, 0.0, 100.0, 10.0]]);
        assert_eq!(two.len(), 2);
        assert_eq!(two[1].text, "______");
        assert_eq!(two[1].rect, [35.0, 0.0, 100.0, 10.0]);
        let one = line_words("Name: ______", [0.0, 0.0, 100.0, 10.0], &[]);
        assert_eq!(one.len(), 1);
        assert!(line_words("   ", [0.0; 4], &[]).is_empty());
    }

    #[test]
    fn values_parse_from_the_json_kotlin_sends() {
        assert_eq!(serde_json::from_str::<FormValue>(r#"{"text":"a"}"#).ok(), Some(FormValue::Text("a".into())));
        assert_eq!(serde_json::from_str::<FormValue>(r#"{"check":true}"#).ok(), Some(FormValue::Check(true)));
        assert_eq!(serde_json::from_str::<FormValue>(r#"{"widget":1}"#).ok(), Some(FormValue::Widget(1)));
        assert_eq!(serde_json::from_str::<FormValue>(r#"{"radio":null}"#).ok(), Some(FormValue::Radio(None)));
        assert_eq!(serde_json::from_str::<FormValue>(r#"{"choice":["fr"]}"#).ok(), Some(FormValue::Choice(vec!["fr".into()])));
    }

    #[test]
    fn detects_an_underscore_blank_on_a_printed_form() {
        // "Name: ________" in Helvetica, and a rule under nothing further down.
        let content = b"BT /F1 12 Tf 72 700 Td (Name: ____________) Tj ET 0 0 0 RG 1 w 72 600 m 300 600 l S";
        let pdf = printed_page(content);
        let s = Session::open(pdf).expect("opens");
        let found = s.form_detect(0).expect("detects");
        assert!(!found.is_empty(), "the blank and the rule are offered");
        assert!(found.iter().all(|b| b.kind == "text"));
    }
}
