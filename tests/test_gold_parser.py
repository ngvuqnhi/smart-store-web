"""Fail-closed EAV parser: unit tests on real observed value shapes."""
import unittest

from shopping_workflow.gold.parser import GoldSpecParser


def row(source, spec_name, value, value_type='string'):
    return {'product_key': 'pk', 'source': source, 'spec_name': spec_name,
            'normalized_value': value, 'raw_value': value,
            'value_type': value_type, 'spec_unit': None}


class ParserTest(unittest.TestCase):
    def setUp(self):
        self.parser = GoldSpecParser()

    def attributes(self, source, *rows):
        return self.parser.parse_product(source, list(rows))['attributes']

    def statuses(self, source, *rows):
        out = self.parser.parse_product(source, list(rows))
        return {r['attribute']: r['value_status'] for r in out['records']}

    # --- Vietnamese number conventions -----------------------------------
    def test_vietnamese_comma_decimal_weight(self):
        self.assertEqual(self.attributes('phucanh', row('phucanh', 'Trọng lượng', '1,7 Kg')),
                         {'weight_kg': 1.7})

    def test_english_parenthetical_kg_beats_lb(self):
        self.assertEqual(self.attributes('phucanh', row('phucanh', 'Trọng lượng', 'Weight: 3.40 lb (1.54 kg)')),
                         {'weight_kg': 1.54})

    def test_plain_english_weight(self):
        self.assertEqual(self.attributes('cellphones', row('cellphones', 'product_weight', '0.899 kg')),
                         {'weight_kg': 0.899})

    def test_unparseable_weight_is_missing_not_invented(self):
        self.assertEqual(self.attributes('cellphones', row('cellphones', 'product_weight', 'Chưa xác định')),
                         {})
        self.assertEqual(self.statuses('cellphones', row('cellphones', 'product_weight', 'Chưa xác định'))['weight_kg'],
                         'missing')

    # --- RAM -------------------------------------------------------------
    def test_cellphones_clean_ram(self):
        self.assertEqual(self.attributes('cellphones', row('cellphones', 'laptop_ram', '16GB')),
                         {'ram_gb': 16})

    def test_phucanh_ram_with_boards(self):
        self.assertEqual(self.attributes('phucanh', row('phucanh', 'Dung lượng RAM', '32Gb (2x16Gb)')),
                         {'ram_gb': 32})

    def test_conflicting_ram_names_are_ambiguous(self):
        statuses = self.statuses('phucanh', row('phucanh', 'Dung lượng RAM', '16Gb'),
                                 row('phucanh', 'Bộ nhớ RAM', '32Gb DDR5 5600'))
        self.assertEqual(statuses['ram_gb'], 'ambiguous')

    def test_agreeing_ram_names_are_ok(self):
        statuses = self.statuses('phucanh', row('phucanh', 'Dung lượng RAM', '16Gb'),
                                 row('phucanh', 'Bộ nhớ RAM', '16Gb DDR5 5600'))
        self.assertEqual(statuses['ram_gb'], 'ok')
        attrs = self.attributes('phucanh', row('phucanh', 'Dung lượng RAM', '16Gb'),
                                row('phucanh', 'Bộ nhớ RAM', '16Gb DDR5 5600'))
        self.assertEqual(attrs, {'ram_gb': 16})

    # --- sentinels ---------------------------------------------------------
    def test_sentinel_is_missing(self):
        self.assertEqual(self.statuses('phucanh', row('phucanh', 'Hỗ trợ RAM tối đa', 'Đang cập nhật'))['max_ram_gb'],
                         'missing')
        self.assertEqual(self.statuses('cellphones', row('cellphones', 'laptop_ram', '-'))['ram_gb'],
                         'missing')
        self.assertEqual(self.statuses('cellphones', row('cellphones', 'laptop_ram', 'no_selection'))['ram_gb'],
                         'missing')

    def test_sms_is_sentinel_only_in_smember_sms_field(self):
        # 'SMS' is a global sentinel nowhere: a real field named smember_sms is
        # simply not mapped (skipped_fields), so it never reaches the parser.
        self.assertEqual(self.attributes('cellphones', row('cellphones', 'smember_sms', 'SMS')), {})

    def test_value_type_number_with_true_is_not_trusted(self):
        # Gold value_type is unreliable: 'True' stored as a number must never
        # become a numeric attribute (tax_vat is skipped, but a mapped field
        # would parse 'True' as non-numeric).
        self.assertIsNone(self.parser._parse_value({'attribute': 'x', 'rule': 'first_num'},
                                                   row('phucanh', 'x', 'True', 'number')))

    # --- storage / display / battery ---------------------------------------
    def test_binary_tb_de_confirmed(self):
        # DE xac nhan TB -> x1024 (registry v20112026, 20/11/2026)
        self.assertEqual(self.attributes('cellphones', row('cellphones', 'hdd_sdd', '1TB'))['storage_gb'],
                         1024)

    def test_gb_plain(self):
        self.assertEqual(self.attributes('phucanh', row('phucanh', 'Dung lượng ổ cứng', '512GB'))['storage_gb'],
                         512)

    def test_display_inch(self):
        self.assertEqual(self.attributes('phucanh', row('phucanh', 'Kích thước màn hình', '14.0inch Full HD'))['display_size_inch'],
                         14)

    def test_battery_wh(self):
        self.assertEqual(self.attributes('cellphones', row('cellphones', 'battery', '42WHrs, 3S1P, 3-cell Li-ion'))['battery_wh'],
                         42)

    def test_battery_cell_only_is_missing(self):
        self.assertEqual(self.statuses('cellphones', row('cellphones', 'battery', '3 cell'))['battery_wh'], 'missing')

    # --- cpu ----------------------------------------------------------------
    def test_cpu_cores_threads(self):
        attrs = self.attributes('phucanh', row('phucanh', 'Số lõi CPU', '16 Cores'),
                                row('phucanh', 'Số luồng', '16 Threads'))
        self.assertEqual(attrs, {'cpu_cores': 16, 'cpu_threads': 16})

    def test_cpu_family_vs_model_no_collision(self):
        attrs = self.attributes('phucanh', row('phucanh', 'Bộ VXL', 'Ultra 7 255H 2.0GHz'),
                                row('phucanh', 'Dòng CPU', 'Ultra 7'))
        self.assertEqual(attrs, {'cpu_model': 'Ultra 7 255H 2.0GHz', 'cpu_family': 'Ultra 7'})

    def test_typo_source_name_hdd_sdd_is_mapped(self):
        self.assertEqual(self.statuses('cellphones', row('cellphones', 'hdd_sdd', '512GB'))['storage_gb'], 'ok')

    # --- text + html ---------------------------------------------------------
    def test_html_is_stripped_not_invented(self):
        attrs = self.attributes('cellphones', row('cellphones', 'macbook_so_nhan_cpu',
                                                  'CPU<br><p style="font-size: 36px;">18 lõi</p>'))
        self.assertEqual(attrs.get('cpu_cores'), 18)

    def test_unmapped_name_produces_no_signal(self):
        self.assertEqual(self.attributes('phucanh', row('phucanh', 'Tên không có trong registry', 'x')), {})
        self.assertEqual(self.parser.parse_product('phucanh', [row('phucanh', 'Tên không có', 'x')])['records'], [])

    def test_macbook_battery_hours_unit_kept_apart_from_wh(self):
        attrs = self.attributes('cellphones', row('cellphones', 'macbook_thoi_luong_pin', '24 giờ'))
        self.assertEqual(attrs, {'battery_hours': 24})


if __name__ == '__main__':
    unittest.main()
