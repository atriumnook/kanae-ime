fn main() {
    uniffi::generate_scaffolding("src/kanae.udl").expect("kanae.udl を読めません");
}
