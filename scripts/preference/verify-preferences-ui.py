"""Headless smoke test against a dedicated LOCAL test instance; creates one synthetic account.

Example: python scripts/preference/verify-preferences-ui.py --url http://127.0.0.1:3000
Requires Python Playwright and an installed Chromium. Does not call a model or alter existing users.
"""
import argparse
import json
import uuid
from pathlib import Path
from playwright.sync_api import sync_playwright, expect


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--url', default='http://127.0.0.1:3000')
    parser.add_argument('--chromium', default='/usr/bin/chromium')
    parser.add_argument('--output', default='target/context-evaluation')
    args = parser.parse_args()
    from urllib.parse import urlparse
    if urlparse(args.url).hostname not in {'127.0.0.1', 'localhost'}:
        raise ValueError('Run only against a dedicated localhost test instance')
    output = Path(args.output)
    output.mkdir(parents=True, exist_ok=True)
    with sync_playwright() as p:
        browser = p.chromium.launch(executable_path=args.chromium, headless=True, args=['--no-sandbox'])
        page = browser.new_page(viewport={'width': 1280, 'height': 900})
        errors = []
        page.on('pageerror', lambda error: errors.append(str(error)))
        page.goto(args.url)
        page.locator('#auth-form input[name=username]').fill('context_ui_' + uuid.uuid4().hex[:10])
        page.locator('#auth-form input[name=password]').fill('local-ui-test-password')
        page.locator('#auth-form [data-register]').click()
        expect(page.locator('.app')).to_be_visible()
        page.locator('#preferences-open').click()
        expect(page.locator('#preferences-dialog')).to_be_visible()
        page.locator('#preferences-form [name=kind]').select_option('TEXTURE')
        page.locator('#preferences-form [name=value]').fill('清爽')
        page.get_by_role('button', name='生成待确认提案', exact=True).click()
        expect(page.locator('#preferences-status')).to_contain_text('尚未生效')
        assert page.request.get(args.url + '/api/preferences').json()['facts'] == []
        page.get_by_role('button', name='确认保存', exact=True).click()
        expect(page.locator('#preferences-status')).to_contain_text('请先勾选')
        assert page.request.get(args.url + '/api/preferences').json()['facts'] == []
        page.locator('#preferences-list input[type=checkbox]').check()
        page.get_by_role('button', name='确认保存', exact=True).click()
        expect(page.locator('#preferences-status')).to_contain_text('已保存')
        fact = page.request.get(args.url + '/api/preferences').json()['facts'][0]
        assert fact['value'] == '清爽'
        page.get_by_role('button', name='修改', exact=True).click()
        page.locator('#preferences-form [name=value]').fill('不黏')
        page.get_by_role('button', name='生成待确认提案', exact=True).click()
        expect(page.locator('#preferences-status')).to_contain_text('尚未生效')
        assert page.request.get(args.url + '/api/preferences').json()['facts'][0]['value'] == '清爽'
        page.locator('#preferences-list input[type=checkbox]').check()
        page.get_by_role('button', name='确认保存', exact=True).click()
        expect(page.locator('#preferences-status')).to_contain_text('已保存')
        changed = page.request.get(args.url + '/api/preferences').json()['facts'][0]
        assert changed['id'] == fact['id'] and changed['version'] == 2 and changed['value'] == '不黏'
        page.screenshot(path=str(output / 'preferences-confirmed.png'))
        page.get_by_role('button', name='删除', exact=True).click()
        expect(page.locator('#preferences-status')).to_contain_text('已删除')
        assert page.request.get(args.url + '/api/preferences').json()['facts'] == []
        page.reload()
        expect(page.locator('.app')).to_be_visible()
        page.locator('#preferences-open').click()
        expect(page.locator('#preferences-list')).to_contain_text('0 项')
        expect(page.locator('#preferences-list')).not_to_contain_text('不黏')
        assert not errors, errors
        browser.close()
    (output / 'phase34-ui.json').write_text(json.dumps({
        'browser': 'headless Chromium', 'syntheticAccount': True,
        'proposalNotActive': True, 'explicitConfirmationRequired': True,
        'editProposalVersioned': True, 'deleteAndReloadPassed': True,
        'javascriptErrors': errors, 'realModelCalls': False,
    }, ensure_ascii=False, indent=2))
    print('Preference UI confirmation/edit/delete/reload: PASS')


if __name__ == '__main__':
    main()
