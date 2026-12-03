import { ComingSoon } from '../../ui';

/** Search: full text (sqlite-wasm FTS5), Strong's, references, notes. Owned by the search feature agent. */
export default function SearchPage() {
  return (
    <ComingSoon
      title="Search"
      subtitle="Find any verse, word or note"
      icon="search"
      items={[
        { icon: 'search', title: 'Full text', text: 'Phrases and word forms across the whole Bible.' },
        { icon: 'link', title: 'Go to a passage', text: 'Type rom 8 28 and jump straight there.' },
        { icon: 'type', title: "Strong's numbers", text: 'Search G26 or H2617, or a Greek or Hebrew word.' },
      ]}
    />
  );
}
