#include "kanae/kanae_mozc.h"

#include <cstdlib>
#include <cstring>
#include <memory>
#include <string>
#include <utility>
#include <vector>

#include "absl/strings/str_cat.h"
#include "absl/strings/str_split.h"
#include "absl/strings/string_view.h"
#include "absl/types/span.h"
#include "base/system_util.h"
#include "composer/composer.h"
#include "composer/table.h"
#include "config/character_form_manager.h"
#include "config/config_handler.h"
#include "converter/attribute.h"
#include "converter/candidate.h"
#include "converter/converter_interface.h"
#include "converter/segments.h"
#include "data_manager/oss/oss_data_manager.h"
#include "dictionary/user_dictionary_util.h"
#include "dictionary/user_pos.h"
#include "engine/engine.h"
#include "protocol/commands.pb.h"
#include "protocol/config.pb.h"
#include "protocol/user_dictionary_storage.pb.h"
#include "request/conversion_request.h"
#include "transliteration/transliteration.h"

using ::mozc::ConversionRequest;
using ::mozc::ConversionRequestBuilder;
using ::mozc::Segment;
using ::mozc::Segments;
using ::mozc::converter::Attribute;
using ::mozc::converter::Candidate;

namespace {

mozc::commands::Request MobileRequest() {
  mozc::commands::Request request;
  request.set_mixed_conversion(true);
  request.set_kana_modifier_insensitive_conversion(false);
  request.set_auto_partial_suggestion(false);
  return request;
}

mozc::config::Config LocalConfig() {
  mozc::config::Config config = mozc::config::ConfigHandler::DefaultConfig();
  config.set_preedit_method(mozc::config::Config::KANA);
  // 使うかどうかは、set_loose が依頼ごとの設定で決める
  config.set_use_kana_modifier_insensitive_conversion(true);
  return config;
}

char Kind(const Segment& segment, const Candidate& candidate) {
  constexpr uint32_t kLearned = Attribute::USER_HISTORY_PREDICTION | Attribute::USER_SEGMENT_HISTORY_REWRITER;
  const bool learned = candidate.attributes & kLearned;
  constexpr uint64_t kCorrected = Attribute::READING_CORRECTION | Attribute::KEY_EXPANDED_IN_DICTIONARY;
  if (candidate.attributes & kCorrected) return learned ? 's' : 'S';
  if (candidate.key.size() > segment.key().size()) return learned ? 'p' : 'P';
  return learned ? 'c' : 'C';
}

void Append(char kind, int id, absl::string_view value, std::string* out) {
  absl::StrAppend(out, "\x1F", absl::string_view(&kind, 1), id, "\x1D", value);
}

void AppendSegment(const Segment& segment, std::string* out) {
  absl::StrAppend(out, segment.key());
  for (int i = 0; i < static_cast<int>(segment.candidates_size()); ++i) {
    const Candidate& c = segment.candidate(i);
    if (c.value.empty() || (c.attributes & Attribute::COMMAND_CANDIDATE)) continue;
    Append(Kind(segment, c), i, c.value, out);
  }
  const int meta = static_cast<int>(segment.meta_candidates_size());
  for (const auto& [type, kind] :
       {std::pair{mozc::transliteration::HIRAGANA, 'H'},
        std::pair{mozc::transliteration::FULL_KATAKANA, 'K'}}) {
    const int index = static_cast<int>(type);
    if (index < meta) Append(kind, -index - 1, segment.meta_candidate(index).value, out);
  }
}

char* ToC(const std::string& s) {
  char* out = static_cast<char*>(std::malloc(s.size() + 1));
  if (out != nullptr) std::memcpy(out, s.c_str(), s.size() + 1);
  return out;
}

}  // namespace

struct KanaeMozc {
  std::unique_ptr<mozc::Engine> engine;
  std::shared_ptr<const mozc::ConverterInterface> converter;
  std::string version;
  mozc::commands::Request request = MobileRequest();
  mozc::config::Config config = LocalConfig();
  mozc::composer::Composer composer{mozc::composer::Table::GetSharedDefaultTable(), request, config};
  // どちらも、先頭に確定済みの文節(前後関係)を同じだけ持つ
  Segments conversion;
  Segments prediction;
  // 直前の1回の確定で学習したもの。取り消しに使う
  std::vector<Segments> learned;

  void SetReading(absl::string_view reading) {
    composer.Reset();
    composer.SetPreeditTextForTestOnly(reading);
  }

  ConversionRequest Request(mozc::RequestType type) const {
    ConversionRequest::Options options;
    options.request_type = type;
    options.incognito_mode = config.incognito_mode();
    return ConversionRequestBuilder()
        .SetComposer(composer)
        .SetRequestView(request)
        .SetConfigView(config)
        .SetOptions(options)
        .Build();
  }

  void Finish(mozc::RequestType type, Segments* segments, bool continues = false) {
    converter->FinishConversion(Request(type), segments);
    if (!continues) learned.clear();
    if (segments->revert_id() != 0) learned.push_back(*segments);
    if (segments != &conversion) conversion = *segments;
    if (segments != &prediction) prediction = *segments;
  }
};

extern "C" {

uint32_t kanae_mozc_abi(void) { return KANAE_MOZC_ABI; }

KanaeMozc* kanae_mozc_open(const char* profile_dir) {
  mozc::SystemUtil::SetUserProfileDirectory(profile_dir);
  auto engine = mozc::Engine::CreateEngine(std::make_unique<mozc::oss::OssDataManager>());
  if (!engine.ok()) return nullptr;
  // 既定では、変換した数字と英字が全角になる
  auto* forms = mozc::config::CharacterFormManager::GetCharacterFormManager();
  for (const char* group : {"0", "A"}) {
    forms->AddConversionRule(group, mozc::config::Config::HALF_WIDTH);
  }
  auto h = std::make_unique<KanaeMozc>();
  h->engine = *std::move(engine);
  h->converter = h->engine->GetConverter();
  h->version = std::string(h->engine->GetDataVersion());
  return h.release();
}

void kanae_mozc_close(KanaeMozc* h) {
  h->engine->Sync();
  h->engine->Wait();
  delete h;
}

const char* kanae_mozc_data_version(KanaeMozc* h) { return h->version.c_str(); }

void kanae_mozc_set_private(KanaeMozc* h, int is_private) {
  h->config.set_incognito_mode(is_private != 0);
}

void kanae_mozc_set_loose(KanaeMozc* h, int is_loose) {
  h->request.set_kana_modifier_insensitive_conversion(is_loose != 0);
}

char* kanae_mozc_convert(KanaeMozc* h, const char* reading, const uint8_t* sizes, size_t count) {
  h->SetReading(reading);
  const ConversionRequest request = h->Request(mozc::RequestType::CONVERSION);
  if (!h->converter->StartConversion(request, &h->conversion)) return nullptr;
  if (count > 0 &&
      !h->converter->ResizeSegments(&h->conversion, request, 0, absl::MakeConstSpan(sizes, count))) {
    return nullptr;
  }
  std::string out;
  for (const Segment& segment : h->conversion.conversion_segments()) {
    if (!out.empty()) out.push_back('\x1E');
    AppendSegment(segment, &out);
  }
  return ToC(out);
}

char* kanae_mozc_predict(KanaeMozc* h, const char* reading) {
  h->SetReading(reading);
  // 前の予測を引き継がせない。同じ読みでも、前後関係が変わっていることがある
  h->prediction.clear_conversion_segments();
  if (!h->converter->StartPrediction(h->Request(mozc::RequestType::SUGGESTION), &h->prediction)) {
    return nullptr;
  }
  std::string out;
  AppendSegment(h->prediction.conversion_segment(0), &out);
  return ToC(out);
}

void kanae_mozc_free(char* result) { std::free(result); }

int kanae_mozc_commit_conversion(KanaeMozc* h, const int32_t* ids, size_t count) {
  if (count == 0 || h->conversion.conversion_segments_size() != count) return 0;
  for (size_t i = 0; i < count; ++i) {
    if (!h->conversion.conversion_segment(i).is_valid_index(ids[i])) return 0;
  }
  for (size_t i = 0; i < count; ++i) {
    if (!h->converter->CommitSegmentValue(&h->conversion, i, ids[i])) return 0;
  }
  h->Finish(mozc::RequestType::CONVERSION, &h->conversion);
  return 1;
}

int kanae_mozc_commit_prediction(KanaeMozc* h, int32_t id) {
  if (h->prediction.conversion_segments_size() != 1 ||
      !h->prediction.conversion_segment(0).is_valid_index(id) ||
      !h->converter->CommitSegmentValue(&h->prediction, 0, id)) {
    return 0;
  }
  h->Finish(mozc::RequestType::SUGGESTION, &h->prediction);
  return 1;
}

void kanae_mozc_commit_text(KanaeMozc* h, const char* reading, const char* text, int continues) {
  h->SetReading(reading);
  h->conversion.InitForCommit(reading, text);
  h->Finish(mozc::RequestType::CONVERSION, &h->conversion, continues != 0);
}

int kanae_mozc_undo_learning(KanaeMozc* h) {
  const int count = static_cast<int>(h->learned.size());
  while (!h->learned.empty()) {
    h->converter->RevertConversion(&h->learned.back());
    h->learned.pop_back();
  }
  kanae_mozc_reset_context(h);
  return count;
}

int kanae_mozc_forget(KanaeMozc* h, const char* reading, const char* text) {
  Segments whole;
  whole.InitForCommit(reading, text);
  bool deleted = h->converter->DeleteCandidateFromHistory(whole, whole.history_segments_size(), 0);
  for (const Segments* segments : {&h->conversion, &h->prediction}) {
    for (size_t i = segments->history_segments_size(); i < segments->segments_size(); ++i) {
      const Segment& segment = segments->segment(i);
      if (segment.key() != reading) continue;
      for (int c = 0; c < static_cast<int>(segment.candidates_size()); ++c) {
        if (segment.candidate(c).value == text) deleted |= h->converter->DeleteCandidateFromHistory(*segments, i, c);
      }
    }
  }
  return deleted;
}

void kanae_mozc_reset_context(KanaeMozc* h) {
  h->converter->ResetConversion(&h->conversion);
  h->converter->ResetConversion(&h->prediction);
  h->learned.clear();
}

int kanae_mozc_set_words(KanaeMozc* h, const char* words) {
  using ::mozc::user_dictionary::UserDictionary;
  mozc::user_dictionary::UserDictionaryStorage storage;
  UserDictionary* dictionary = storage.add_dictionaries();
  for (absl::string_view line : absl::StrSplit(words, '\x1E', absl::SkipEmpty())) {
    const std::vector<std::string> fields = absl::StrSplit(line, '\x1F');
    if (fields.size() != 3) continue;
    UserDictionary::Entry entry;
    entry.set_key(fields[0]);
    entry.set_value(fields[1]);
    const UserDictionary::PosType pos = mozc::dictionary::UserPos::ToPosType(fields[2]);
    const bool known = UserDictionary::PosType_IsValid(pos) && pos != UserDictionary::NO_POS;
    entry.set_pos(known ? pos : UserDictionary::NOUN);
    if (mozc::user_dictionary::ValidateEntry(entry).ok()) *dictionary->add_entries() = std::move(entry);
  }
  h->engine->Wait();
  // ファイルを通さずに渡す口は、試験用と名の付いたここにしかない
  return h->engine->GetModulesForTesting().GetUserDictionary().Load(storage) ? dictionary->entries_size() : 0;
}

char* kanae_mozc_reading(KanaeMozc* h, const char* text) {
  Segments segments;
  if (!h->converter->StartReverseConversion(&segments, text)) return nullptr;
  std::string out;
  for (const Segment& segment : segments) {
    if (segment.candidates_size() == 0) return nullptr;
    absl::StrAppend(&out, segment.candidate(0).value);
  }
  return ToC(out);
}

void kanae_mozc_sync(KanaeMozc* h) { h->engine->Sync(); }

void kanae_mozc_clear_history(KanaeMozc* h) {
  kanae_mozc_reset_context(h);
  h->engine->ClearUserHistory();
  h->engine->ClearUserPrediction();
}

}  // extern "C"
