fn main() {
    println!("cargo:rerun-if-changed=recursos");
    #[cfg(windows)]
    {
        let mut r = winresource::WindowsResource::new();
        r.set_icon_with_id("recursos/app.ico", "1")
            .set_icon_with_id("recursos/video.ico", "2")
            .set_icon_with_id("recursos/audio.ico", "3")
            .set_icon_with_id("recursos/imagen.ico", "4")
            .set_language(0x440A) // español (El Salvador)
            .set("ProductName", "Repromedia")
            .set("FileDescription", "Repromedia")
            .set("CompanyName", "Bernardo Funes")
            .set("LegalCopyright", "© 2026 Bernardo Funes")
            .set("OriginalFilename", "Repromedia.exe")
            .set_manifest(include_str!("recursos/app.manifest"));
        r.compile().expect("recursos de Windows");
    }
}
