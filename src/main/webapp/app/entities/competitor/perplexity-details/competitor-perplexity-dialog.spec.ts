import { HttpHeaders, HttpResponse } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';
import { NgbActiveModal } from '@ng-bootstrap/ng-bootstrap/modal';
import { of, Subject } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { IPerplexityDraft, IPerplexityResponse } from '../perplexity-response.model';
import { CompetitorService } from '../service/competitor.service';
import { CompetitorPerplexityDialog } from './competitor-perplexity-dialog';

describe('Perplexity report dialog', () => {
  const saved: IPerplexityResponse = {
    competitorName: 'BBC',
    generatedAt: '2026-12-11T12:20:15Z',
    mock: false,
    summary: 'Saved',
    latestUpdates: [],
    sources: [],
    markdown: '# Saved',
  };
  const draft: IPerplexityDraft = {
    draftId: 'draft-id',
    competitorId: 7,
    report: saved,
    updatedAt: saved.generatedAt,
    messages: [],
  };
  const api = {
    getPerplexityDetails: vi.fn(),
    createDraft: vi.fn(),
    sendQuestion: vi.fn(),
    saveDraft: vi.fn(),
    cancelDraft: vi.fn(),
  };
  let dialog: CompetitorPerplexityDialog;
  beforeEach(() => {
    vi.resetAllMocks();
    api.getPerplexityDetails.mockReturnValue(
      of(new HttpResponse({ body: saved, headers: new HttpHeaders({ 'X-Perplexity-Live': 'true' }) })),
    );
    api.createDraft.mockReturnValue(of(draft));
    api.cancelDraft.mockReturnValue(of(null));
    TestBed.configureTestingModule({
      providers: [
        { provide: CompetitorService, useValue: api },
        { provide: NgbActiveModal, useValue: { close: vi.fn() } },
      ],
    });
    const fixture = TestBed.createComponent(CompetitorPerplexityDialog);
    dialog = fixture.componentInstance;
    dialog.competitor = { id: 7, competitorName: 'BBC' };
    dialog.canEdit = true;
    dialog.load();
    fixture.detectChanges();
    expect(fixture.nativeElement.textContent).toContain('Saved');
  });
  afterEach(() => {
    vi.restoreAllMocks();
  });

  it('only reads on open and never starts a paid call after refusal', () => {
    expect(api.createDraft).not.toHaveBeenCalled();
    vi.spyOn(window, 'confirm').mockReturnValue(false);
    dialog.start('LIVE');
    expect(api.createDraft).not.toHaveBeenCalled();
    dialog.start('SAVED');
    dialog.question.set('Shorten');
    dialog.send();
    expect(api.sendQuestion).not.toHaveBeenCalled();
    dialog.cancel();
    expect(api.cancelDraft).toHaveBeenCalledWith(7, 'draft-id');
    expect(api.saveDraft).not.toHaveBeenCalled();
    expect(dialog.details()).toEqual(saved);
  });

  it('sends once, previews the result and only commits on Save', () => {
    vi.spyOn(window, 'confirm').mockReturnValue(true);
    const response = new Subject<IPerplexityDraft>();
    const revised = { ...saved, summary: 'Updated', markdown: '# Updated' };
    api.sendQuestion.mockReturnValue(response);
    api.saveDraft.mockReturnValue(of(revised));
    dialog.start('SAVED');
    dialog.question.set('  Shorten  ');
    dialog.send();
    dialog.send();
    expect(api.sendQuestion).toHaveBeenCalledExactlyOnceWith(7, 'draft-id', 'Shorten', true);
    response.next({ ...draft, report: revised });
    response.complete();
    expect(dialog.saved()).toEqual(saved);
    expect(dialog.details()).toEqual(revised);
    expect(api.saveDraft).not.toHaveBeenCalled();
    dialog.save();
    expect(api.saveDraft).toHaveBeenCalledExactlyOnceWith(7, 'draft-id');
    expect(dialog.saved()).toEqual(revised);
    expect(dialog.draft()).toBeNull();
  });

  it('prevents a mock from overwriting a real report and respects view-only access', () => {
    dialog.canEdit = false;
    dialog.start('SAVED');
    expect(api.createDraft).not.toHaveBeenCalled();
    dialog.canEdit = true;
    api.createDraft.mockReturnValue(of({ ...draft, report: { ...saved, mock: true } }));
    dialog.start('MOCK');
    dialog.save();
    expect(api.saveDraft).not.toHaveBeenCalled();
  });
});
